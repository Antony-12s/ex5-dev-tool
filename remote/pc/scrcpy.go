package main

import (
	"errors"
	"os"
	"os/exec"
	"path/filepath"
	"runtime"
	"sort"
	"strings"
	"sync"
	"time"
)

// viewOnly makes the car viewer a picture only (scrcpy --no-control). The car screen is touch, so
// mouse and keyboard are on by default. No UI for this yet.
const viewOnly = false

// scrcpyArgs builds the scrcpy arguments for the car behind the local adb listener. Only flags that
// leave the car as it is: no --turn-screen-off, no --power-off-on-close, no --stay-awake.
func scrcpyArgs(serial, car string, viewOnly bool) []string {
	a := []string{
		"-s", serial,
		"--window-title", car + " - Car viewer",
		"--no-audio",
		"--max-fps", "30",
		"--video-bit-rate", "4M",
	}
	if viewOnly {
		a = append(a, "--no-control")
	}
	return a
}

// finder looks for scrcpy. Every field is injectable so tests do not depend on this PC.
type finder struct {
	goos   string
	look   func(string) (string, error)
	glob   func(string) ([]string, error)
	exists func(string) bool
	env    func(string) string
}

func sysFinder() finder {
	return finder{goos: runtime.GOOS, look: exec.LookPath, glob: filepath.Glob, env: os.Getenv,
		exists: func(p string) bool { st, err := os.Stat(p); return err == nil && !st.IsDir() }}
}

// installHint is the one command that installs scrcpy on goos.
func installHint(goos string) string {
	switch goos {
	case "windows":
		return "winget install Genymobile.scrcpy"
	case "darwin":
		return "brew install scrcpy"
	}
	return "apt install scrcpy"
}

func errNoScrcpy(goos string) error {
	return errors.New("scrcpy is not installed. Install it with: " + installHint(goos) + ", then try again.")
}

// find returns the scrcpy binary: PATH first, then where the usual installers put it (a window
// started from Finder or a desktop menu often has a short PATH).
func (f finder) find() (string, error) {
	if p, err := f.look("scrcpy"); err == nil {
		return p, nil
	}
	var spots []string
	switch f.goos {
	case "windows":
		if la := f.env("LOCALAPPDATA"); la != "" {
			pkgs := filepath.Join(la, "Microsoft", "WinGet", "Packages", "Genymobile.scrcpy*")
			for _, pat := range []string{filepath.Join(pkgs, "*", "scrcpy.exe"), filepath.Join(pkgs, "scrcpy.exe")} {
				m, _ := f.glob(pat)
				sort.Sort(sort.Reverse(sort.StringSlice(m))) // newest version folder first
				spots = append(spots, m...)
			}
		}
		if home := f.env("USERPROFILE"); home != "" {
			spots = append(spots, filepath.Join(home, "scoop", "shims", "scrcpy.exe"))
		}
	case "darwin":
		spots = []string{"/opt/homebrew/bin/scrcpy", "/usr/local/bin/scrcpy", "/opt/local/bin/scrcpy"}
	default:
		spots = []string{"/usr/bin/scrcpy", "/usr/local/bin/scrcpy", "/snap/bin/scrcpy"}
		if home := f.env("HOME"); home != "" {
			spots = append(spots, filepath.Join(home, ".local", "bin", "scrcpy"))
		}
	}
	for _, p := range spots {
		if f.exists(p) {
			return p, nil
		}
	}
	return "", errNoScrcpy(f.goos)
}

// findScrcpy is the finder used by the window. Tests replace it.
var findScrcpy = func() (string, error) { return sysFinder().find() }

// viewer is the one scrcpy child of this window. The child is not waited on by the caller; a
// goroutine reaps it and reports an unexpected exit.
type viewer struct {
	mu     sync.Mutex
	cmd    *exec.Cmd
	done   chan struct{}
	killed bool
}

// start launches bin unless a viewer is already running (then it returns false and does nothing).
// onExit gets the last scrcpy error line when the child ends by itself with a failure.
func (v *viewer) start(bin string, args, env []string, onExit func(msg string)) (bool, error) {
	v.mu.Lock()
	defer v.mu.Unlock()
	if v.cmd != nil {
		return false, nil
	}
	out := &tail{}
	cmd := exec.Command(bin, args...)
	cmd.Env = append(os.Environ(), env...)
	cmd.Stdout, cmd.Stderr = out, out
	cmd.WaitDelay = 2 * time.Second // an adb server started by scrcpy may keep the pipes open
	hideConsole(cmd)
	if err := cmd.Start(); err != nil {
		return false, errors.New("Cannot start scrcpy: " + err.Error())
	}
	done := make(chan struct{})
	v.cmd, v.done, v.killed = cmd, done, false
	go func() {
		err := cmd.Wait()
		v.mu.Lock()
		killed := v.killed
		if v.cmd == cmd {
			v.cmd = nil
		}
		v.mu.Unlock()
		close(done)
		if err != nil && !killed && onExit != nil {
			onExit("Car viewer closed: " + out.lastLine())
		}
	}()
	return true, nil
}

func (v *viewer) running() bool {
	v.mu.Lock()
	defer v.mu.Unlock()
	return v.cmd != nil
}

// stop kills the child, if any, and waits until it is gone.
func (v *viewer) stop() {
	v.mu.Lock()
	cmd, done := v.cmd, v.done
	if cmd != nil {
		v.killed = true
		cmd.Process.Kill()
	}
	v.mu.Unlock()
	if done != nil {
		select {
		case <-done:
		case <-time.After(5 * time.Second):
		}
	}
}

// tail keeps the last few KB a child prints.
type tail struct {
	mu  sync.Mutex
	buf []byte
}

func (t *tail) Write(p []byte) (int, error) {
	t.mu.Lock()
	t.buf = append(t.buf, p...)
	if n := len(t.buf); n > 4096 {
		t.buf = t.buf[n-4096:]
	}
	t.mu.Unlock()
	return len(p), nil
}

// lastLine prefers scrcpy's last ERROR line, else its last line.
func (t *tail) lastLine() string {
	t.mu.Lock()
	s := string(t.buf)
	t.mu.Unlock()
	var last string
	for _, l := range strings.Split(s, "\n") {
		l = strings.TrimSpace(l)
		if l == "" {
			continue
		}
		if strings.HasPrefix(l, "ERROR:") {
			last = l
		} else if !strings.HasPrefix(last, "ERROR:") {
			last = l
		}
	}
	if last == "" {
		return "scrcpy exited"
	}
	return last
}
