package main

import (
	"errors"
	"os/exec"
	"runtime"
	"strings"
)

// termSpec is the process that opens a terminal window running adb shell.
type termSpec struct {
	Path string
	Args []string
	Dir  string // working directory; on Windows adb runs from here so no path needs quoting
}

var (
	errNoAdb  = errors.New("adb was not found. Install Android platform-tools and add adb to PATH.")
	errNoTerm = errors.New("No terminal app was found to open the adb shell.")
)

// linuxTerms are tried in order, each with the flag that runs a command.
var linuxTerms = []struct{ name, flag string }{
	{"x-terminal-emulator", "-e"},
	{"gnome-terminal", "--"},
	{"konsole", "-e"},
	{"xfce4-terminal", "-x"},
	{"xterm", "-e"},
}

// termCmd builds the command that opens a terminal running `adb -s target shell`. It does not run
// anything: goos and look (exec.LookPath) are passed in so every OS can be tested anywhere.
func termCmd(goos string, look func(string) (string, error), adb, target string) (termSpec, error) {
	if adb == "" {
		return termSpec{}, errNoAdb
	}
	if !safeTarget(target) {
		return termSpec{}, errors.New("bad adb address: " + target)
	}
	switch goos {
	case "windows":
		// cmd /k keeps the window open after adb ends, so a refusal stays readable. adb runs by
		// bare name from its own folder (cmd looks in the current folder first): no nested quotes.
		dir, name := "", adb
		if strings.ContainsAny(adb, `\/`) {
			dir, name = winSplit(adb)
		}
		shell := []string{"cmd", "/k", name, "-s", target, "shell"}
		if wt, err := look("wt.exe"); err == nil {
			args := []string{"new-tab", "--title", "EX5 shell"}
			if dir != "" {
				if strings.HasSuffix(dir, `\`) {
					dir += "." // "C:\" would escape its closing quote
				}
				args = append(args, "-d", dir)
			}
			return termSpec{Path: wt, Args: append(args, shell...), Dir: dir}, nil
		}
		cmd, err := look("cmd.exe")
		if err != nil {
			return termSpec{}, errNoTerm
		}
		return termSpec{Path: cmd, Args: append([]string{"/c", "start", "EX5 shell"}, shell...), Dir: dir}, nil
	case "darwin":
		osa, err := look("osascript")
		if err != nil {
			return termSpec{}, errNoTerm
		}
		line := shQuote(adb) + " -s " + target + " shell"
		return termSpec{Path: osa, Args: []string{
			"-e", `tell application "Terminal" to do script "` + asQuote(line) + `"`,
			"-e", `tell application "Terminal" to activate`,
		}}, nil
	default:
		for _, t := range linuxTerms {
			if p, err := look(t.name); err == nil {
				return termSpec{Path: p, Args: []string{t.flag, adb, "-s", target, "shell"}}, nil
			}
		}
		return termSpec{}, errNoTerm
	}
}

// safeTarget accepts host:port made of plain characters only, so it is safe in any command line.
func safeTarget(s string) bool {
	if !strings.Contains(s, ":") {
		return false
	}
	return strings.Trim(s, "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ.:-[]") == ""
}

// shQuote quotes s for a POSIX shell.
// winSplit splits a Windows path at its last separator (filepath would use the host OS rules).
func winSplit(p string) (dir, name string) {
	i := strings.LastIndexAny(p, `\/`)
	if i < 0 {
		return "", p
	}
	dir = p[:i]
	if dir == "" || strings.HasSuffix(dir, ":") {
		dir += `\` // "C:" alone means the current folder of that drive
	}
	return dir, p[i+1:]
}

func shQuote(s string) string { return "'" + strings.ReplaceAll(s, "'", `'\''`) + "'" }

// asQuote escapes s for an AppleScript string literal.
func asQuote(s string) string { return strings.NewReplacer(`\`, `\\`, `"`, `\"`).Replace(s) }

// startCmd starts the terminal detached; tests replace it.
var startCmd = func(c *exec.Cmd) error {
	detach(c)
	if err := c.Start(); err != nil {
		return err
	}
	go c.Wait() // reap it; never block on the terminal
	return nil
}

// openTerminal opens the user's terminal with an adb shell on target (the session's adb address).
func openTerminal(target string) error {
	adb, ok := adbBin()
	if !ok {
		adb = ""
	}
	s, err := termCmd(runtime.GOOS, exec.LookPath, adb, target)
	if err != nil {
		return err
	}
	c := exec.Command(s.Path, s.Args...)
	c.Dir = s.Dir
	if err := startCmd(c); err != nil {
		return errors.New("Cannot open a terminal: " + err.Error())
	}
	return nil
}
