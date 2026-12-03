package main

import (
	"errors"
	"os"
	"path/filepath"
	"reflect"
	"strings"
	"testing"
	"time"
)

// With EX5_FAKE_SCRCPY set, the test binary plays scrcpy: it writes its arguments and $ADB to that
// file, then waits like a viewer window would. init runs before the test flags are parsed, so
// scrcpy's own flags never reach the testing package.
func init() {
	out := os.Getenv("EX5_FAKE_SCRCPY")
	if out == "" {
		return
	}
	os.WriteFile(out, []byte(strings.Join(os.Args[1:], "\n")+"\nADB="+os.Getenv("ADB")), 0o600)
	if os.Getenv("EX5_FAKE_SCRCPY_FAIL") != "" {
		os.Stderr.WriteString("INFO: scrcpy 5.0.1\nERROR: Could not find any ADB device\n")
		os.Exit(1)
	}
	time.Sleep(2 * time.Minute)
	os.Exit(0)
}

// fakeScrcpy makes findScrcpy return this test binary and adbBin a fixed path; it returns the file
// the fake child writes its arguments to.
func fakeScrcpy(t *testing.T) string {
	t.Helper()
	out := filepath.Join(t.TempDir(), "args.txt")
	t.Setenv("EX5_FAKE_SCRCPY", out)
	exe, err := os.Executable()
	if err != nil {
		t.Fatal(err)
	}
	origF, origA := findScrcpy, adbBin
	findScrcpy = func() (string, error) { return exe, nil }
	adbBin = func() (string, bool) { return `C:\sdk\adb.exe`, true }
	t.Cleanup(func() { findScrcpy, adbBin = origF, origA })
	return out
}

func waitFile(t *testing.T, p string) string {
	t.Helper()
	end := time.Now().Add(10 * time.Second)
	for time.Now().Before(end) {
		if b, err := os.ReadFile(p); err == nil && strings.Contains(string(b), "ADB=") {
			return string(b)
		}
		time.Sleep(20 * time.Millisecond)
	}
	t.Fatal("fake scrcpy did not start")
	return ""
}

func TestScrcpyArgs(t *testing.T) {
	base := []string{"-s", "127.0.0.1:17555", "--window-title", "EX5 1 - Car viewer",
		"--no-audio", "--max-fps", "30", "--video-bit-rate", "4M"}
	for _, tc := range []struct {
		car  string
		view bool
		want []string
	}{
		{"EX5 1", false, base},
		{"EX5 1", true, append(append([]string{}, base...), "--no-control")},
		{"Daily car", false, append(append(append([]string{}, base[:3]...), "Daily car - Car viewer"), base[4:]...)},
	} {
		got := scrcpyArgs("127.0.0.1:17555", tc.car, tc.view)
		if !reflect.DeepEqual(got, tc.want) {
			t.Errorf("%q view=%v:\n got %q\nwant %q", tc.car, tc.view, got, tc.want)
		}
		for _, bad := range []string{"--turn-screen-off", "-S", "--power-off-on-close", "--stay-awake", "-w"} {
			for _, a := range got {
				if a == bad {
					t.Errorf("%s changes the car", bad)
				}
			}
		}
	}
	if viewOnly {
		t.Error("viewOnly must default to false (the car screen is touch)")
	}
}

func TestScrcpyFinder(t *testing.T) {
	winget := `C:\L\Microsoft\WinGet\Packages\Genymobile.scrcpy_x\scrcpy-win64-v5.0.1\scrcpy.exe`
	for _, tc := range []struct {
		name, goos string
		path       bool     // on PATH
		globs      []string // what the WinGet glob finds
		files      []string // what exists
		want       string   // "" = not found
	}{
		{"path wins", "windows", true, []string{winget}, []string{winget}, "/on/path/scrcpy"},
		{"winget", "windows", false, []string{winget, `C:\L\Microsoft\WinGet\Packages\Genymobile.scrcpy_x\scrcpy-win64-v4.0\scrcpy.exe`}, []string{winget}, winget},
		{"scoop", "windows", false, nil, []string{filepath.Join(`C:\U`, "scoop", "shims", "scrcpy.exe")}, filepath.Join(`C:\U`, "scoop", "shims", "scrcpy.exe")},
		{"windows none", "windows", false, nil, nil, ""},
		{"brew arm", "darwin", false, nil, []string{"/opt/homebrew/bin/scrcpy"}, "/opt/homebrew/bin/scrcpy"},
		{"brew intel", "darwin", false, nil, []string{"/usr/local/bin/scrcpy"}, "/usr/local/bin/scrcpy"},
		{"mac none", "darwin", false, nil, nil, ""},
		{"apt", "linux", false, nil, []string{"/usr/bin/scrcpy"}, "/usr/bin/scrcpy"},
		{"snap", "linux", false, nil, []string{"/snap/bin/scrcpy"}, "/snap/bin/scrcpy"},
		{"linux none", "linux", false, nil, nil, ""},
	} {
		var globbed []string
		f := finder{
			goos: tc.goos,
			look: func(string) (string, error) {
				if tc.path {
					return "/on/path/scrcpy", nil
				}
				return "", errors.New("not found")
			},
			glob: func(p string) ([]string, error) {
				globbed = append(globbed, p)
				if strings.HasSuffix(p, filepath.Join("*", "scrcpy.exe")) {
					return append([]string{}, tc.globs...), nil
				}
				return nil, nil
			},
			exists: func(p string) bool {
				for _, x := range tc.files {
					if x == p {
						return true
					}
				}
				return false
			},
			env: func(k string) string {
				return map[string]string{"LOCALAPPDATA": `C:\L`, "USERPROFILE": `C:\U`, "HOME": "/home/u"}[k]
			},
		}
		got, err := f.find()
		if got != tc.want {
			t.Errorf("%s: got %q want %q", tc.name, got, tc.want)
		}
		if tc.want == "" {
			if err == nil || !strings.Contains(err.Error(), installHint(tc.goos)) {
				t.Errorf("%s: error %v lacks the install hint", tc.name, err)
			}
		}
		if tc.goos == "windows" && !tc.path {
			want := filepath.Join(`C:\L`, "Microsoft", "WinGet", "Packages", "Genymobile.scrcpy*", "*", "scrcpy.exe")
			if len(globbed) == 0 || globbed[0] != want {
				t.Errorf("%s: globbed %q", tc.name, globbed)
			}
		}
	}
}

func TestScrcpyNotInstalledMessage(t *testing.T) {
	for goos, want := range map[string]string{
		"windows": "scrcpy is not installed. Install it with: winget install Genymobile.scrcpy, then try again.",
		"darwin":  "scrcpy is not installed. Install it with: brew install scrcpy, then try again.",
		"linux":   "scrcpy is not installed. Install it with: apt install scrcpy, then try again.",
	} {
		if got := errNoScrcpy(goos).Error(); got != want {
			t.Errorf("%s: %q", goos, got)
		}
	}
	// Through the controller: the error reaches the caller and nothing starts.
	c := newTestController(t, "")
	c.cancel = func() {} // pretend a session is open
	orig := findScrcpy
	findScrcpy = func() (string, error) { return "", errNoScrcpy("windows") }
	t.Cleanup(func() { findScrcpy = orig })
	if ok, err := c.openViewer("EX5 1", nil); ok || err == nil || !strings.Contains(err.Error(), "winget install Genymobile.scrcpy") {
		t.Fatal(ok, err)
	}
	if c.view.running() {
		t.Fatal("a viewer runs without scrcpy")
	}
}

func TestViewerNeedsSession(t *testing.T) {
	fakeScrcpy(t)
	c := newTestController(t, "")
	if ok, err := c.openViewer("EX5 1", nil); ok || err == nil {
		t.Fatal("viewer opened without a session", ok, err)
	}
}

func TestViewerStartsOnceAndPassesADB(t *testing.T) {
	out := fakeScrcpy(t)
	c := newTestController(t, "")
	c.listen = adbAddr(defaultAdbPort)
	c.cancel = func() {}
	t.Cleanup(c.view.stop)
	ok, err := c.openViewer("EX5 1", nil)
	if !ok || err != nil {
		t.Fatal(ok, err)
	}
	got := waitFile(t, out)
	want := strings.Join(scrcpyArgs(adbAddr(defaultAdbPort), "EX5 1", false), "\n") + "\nADB=" + `C:\sdk\adb.exe`
	if got != want {
		t.Fatalf("child got\n%s\nwant\n%s", got, want)
	}
	pid := c.view.cmd.Process.Pid
	// A second click while the window is open starts nothing.
	ok, err = c.openViewer("EX5 1", nil)
	if ok || err != nil || c.view.cmd.Process.Pid != pid {
		t.Fatal("second click started another scrcpy", ok, err)
	}
}

func TestViewerKilledWhenSessionEnds(t *testing.T) {
	noAdb(t)
	fakeScrcpy(t)
	c := newTestController(t, fakeGate(t, "OK", ""))
	if _, _, err := addDevice(c.path, "tcEXAMPLEADDRESS", "EX5 1"); err != nil {
		t.Fatal(err)
	}
	evs := make(chan string, 10)
	if err := c.connect("T7GA-PF4R", "123456", func(s, _ string) { evs <- s }); err != nil {
		t.Fatal(err)
	}
	waitEv(t, evs, "gate")
	if ok, err := c.openViewer("EX5 1", nil); !ok || err != nil {
		t.Fatal(ok, err)
	}
	done := c.view.done
	c.disconnect()
	waitEv(t, evs, "ended")
	select {
	case <-done:
	case <-time.After(5 * time.Second):
		t.Fatal("scrcpy still running after the session ended")
	}
	if c.view.running() {
		t.Fatal("viewer still marked running")
	}
}

func TestViewerReportsOwnFailure(t *testing.T) {
	fakeScrcpy(t)
	t.Setenv("EX5_FAKE_SCRCPY_FAIL", "1")
	c := newTestController(t, "")
	c.cancel = func() {}
	msg := make(chan string, 1)
	if ok, err := c.openViewer("EX5 1", func(m string) { msg <- m }); !ok || err != nil {
		t.Fatal(ok, err)
	}
	select {
	case m := <-msg:
		if m != "Car viewer closed: ERROR: Could not find any ADB device" {
			t.Fatal(m)
		}
	case <-time.After(10 * time.Second):
		t.Fatal("no exit report")
	}
}

func waitEv(t *testing.T, evs chan string, want string) {
	t.Helper()
	end := time.After(10 * time.Second)
	for {
		select {
		case s := <-evs:
			if s == want {
				return
			}
		case <-end:
			t.Fatal("no", want, "event")
		}
	}
}
