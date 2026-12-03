package main

import (
	"errors"
	"os/exec"
	"reflect"
	"strings"
	"testing"
)

// lookIn fakes exec.LookPath with the given installed programs.
func lookIn(have map[string]string) func(string) (string, error) {
	return func(name string) (string, error) {
		if p, ok := have[name]; ok {
			return p, nil
		}
		return "", exec.ErrNotFound
	}
}

func TestTermCmd(t *testing.T) {
	const tgt = "127.0.0.1:17555"
	adbW := `C:\Program Files\platform-tools\adb.exe`
	wt := map[string]string{"wt.exe": `C:\WA\wt.exe`, "cmd.exe": `C:\W\cmd.exe`}
	cmdOnly := map[string]string{"cmd.exe": `C:\W\cmd.exe`}
	tests := []struct {
		name, goos string
		have       map[string]string
		adb        string
		want       termSpec
		err        error
	}{
		{"windows terminal", "windows", wt, adbW, termSpec{`C:\WA\wt.exe`,
			[]string{"new-tab", "--title", "EX5 shell", "-d", `C:\Program Files\platform-tools`, "cmd", "/k", "adb.exe", "-s", tgt, "shell"},
			`C:\Program Files\platform-tools`}, nil},
		{"windows cmd fallback", "windows", cmdOnly, adbW, termSpec{`C:\W\cmd.exe`,
			[]string{"/c", "start", "EX5 shell", "cmd", "/k", "adb.exe", "-s", tgt, "shell"},
			`C:\Program Files\platform-tools`}, nil},
		{"windows adb in drive root", "windows", wt, `C:\adb.exe`, termSpec{`C:\WA\wt.exe`,
			[]string{"new-tab", "--title", "EX5 shell", "-d", `C:\.`, "cmd", "/k", "adb.exe", "-s", tgt, "shell"}, `C:\.`}, nil},
		{"windows bare adb", "windows", cmdOnly, "adb", termSpec{`C:\W\cmd.exe`,
			[]string{"/c", "start", "EX5 shell", "cmd", "/k", "adb", "-s", tgt, "shell"}, ""}, nil},
		{"windows nothing", "windows", nil, adbW, termSpec{}, errNoTerm},
		{"mac", "darwin", map[string]string{"osascript": "/usr/bin/osascript"}, "/Users/a b/it's/adb", termSpec{"/usr/bin/osascript", []string{
			"-e", `tell application "Terminal" to do script "'/Users/a b/it'\\''s/adb' -s 127.0.0.1:17555 shell"`,
			"-e", `tell application "Terminal" to activate`}, ""}, nil},
		{"mac no osascript", "darwin", nil, "/x/adb", termSpec{}, errNoTerm},
		{"linux debian alternative", "linux", map[string]string{"x-terminal-emulator": "/usr/bin/x-terminal-emulator", "xterm": "/usr/bin/xterm"}, "/opt/a b/adb",
			termSpec{"/usr/bin/x-terminal-emulator", []string{"-e", "/opt/a b/adb", "-s", tgt, "shell"}, ""}, nil},
		{"linux gnome", "linux", map[string]string{"gnome-terminal": "/g", "konsole": "/k"}, "adb",
			termSpec{"/g", []string{"--", "adb", "-s", tgt, "shell"}, ""}, nil},
		{"linux konsole", "linux", map[string]string{"konsole": "/k", "xterm": "/x"}, "adb", termSpec{"/k", []string{"-e", "adb", "-s", tgt, "shell"}, ""}, nil},
		{"linux xfce", "linux", map[string]string{"xfce4-terminal": "/f"}, "adb", termSpec{"/f", []string{"-x", "adb", "-s", tgt, "shell"}, ""}, nil},
		{"linux xterm", "linux", map[string]string{"xterm": "/x"}, "adb", termSpec{"/x", []string{"-e", "adb", "-s", tgt, "shell"}, ""}, nil},
		{"linux nothing", "linux", nil, "adb", termSpec{}, errNoTerm},
		{"no adb", "windows", wt, "", termSpec{}, errNoAdb},
	}
	for _, tc := range tests {
		t.Run(tc.name, func(t *testing.T) {
			got, err := termCmd(tc.goos, lookIn(tc.have), tc.adb, tgt)
			if !errors.Is(err, tc.err) {
				t.Fatalf("err = %v, want %v", err, tc.err)
			}
			if err == nil && !reflect.DeepEqual(got, tc.want) {
				t.Fatalf("got  %q\nwant %q", got, tc.want)
			}
		})
	}
}

func TestTermCmdRefusesOddTarget(t *testing.T) {
	for _, tgt := range []string{"", "127.0.0.1", "127.0.0.1:1 & calc", `x:1"`, "a:1;b"} {
		if _, err := termCmd("windows", lookIn(map[string]string{"cmd.exe": "cmd"}), "adb", tgt); err == nil {
			t.Errorf("%q accepted", tgt)
		}
	}
	if _, err := termCmd("linux", lookIn(map[string]string{"xterm": "/x"}), "adb", "[::1]:17555"); err != nil {
		t.Error("IPv6 target refused:", err)
	}
}

func TestOpenTerminalErrors(t *testing.T) {
	noAdb(t)
	if err := openTerminal("127.0.0.1:17555"); !errors.Is(err, errNoAdb) {
		t.Fatal(err)
	}
	orig, origStart := adbBin, startCmd
	t.Cleanup(func() { adbBin, startCmd = orig, origStart })
	adbBin = func() (string, bool) { return "adb", true }
	var got *exec.Cmd
	startCmd = func(c *exec.Cmd) error { got = c; return errors.New("boom") }
	err := openTerminal("127.0.0.1:17555")
	if err == nil || !strings.Contains(err.Error(), "boom") {
		t.Fatal(err)
	}
	if got == nil || !strings.Contains(strings.Join(got.Args, " "), "adb -s 127.0.0.1:17555 shell") {
		t.Fatal("not started with the adb shell command:", got)
	}
}
