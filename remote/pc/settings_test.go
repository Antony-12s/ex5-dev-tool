package main

import (
	"net"
	"os"
	"path/filepath"
	"strconv"
	"strings"
	"testing"
)

func TestParsePort(t *testing.T) {
	for _, tc := range []struct {
		in   string
		want int
		ok   bool
	}{
		{"17555", 17555, true},
		{" 1024 ", 1024, true},
		{"65535", 65535, true},
		{"1023", 0, false},
		{"65536", 0, false},
		{"0", 0, false},
		{"-5", 0, false},
		{"", 0, false},
		{"17a55", 0, false},
	} {
		got, err := parsePort(tc.in)
		if (err == nil) != tc.ok || got != tc.want {
			t.Errorf("parsePort(%q) = %d, %v", tc.in, got, err)
		}
		if err != nil && err != errPortRange {
			t.Errorf("parsePort(%q) error %v", tc.in, err)
		}
	}
}

func TestSettingsLoadSave(t *testing.T) {
	path := filepath.Join(t.TempDir(), "ex5remote", "settings.json")
	if s := loadSettings(path); s.AdbPort != defaultAdbPort {
		t.Fatal("missing file:", s)
	}
	if err := saveSettings(path, settings{AdbPort: 18000}); err != nil {
		t.Fatal(err)
	}
	if s := loadSettings(path); s.AdbPort != 18000 {
		t.Fatal("saved port not read:", s)
	}
	for _, bad := range []string{"{not json", `{"adbPort": 80}`, `{"adbPort": 70000}`} {
		os.WriteFile(path, []byte(bad), 0o600)
		if s := loadSettings(path); s.AdbPort != defaultAdbPort {
			t.Fatalf("%s: got %d", bad, s.AdbPort)
		}
	}
}

// The window reads and writes settings.json beside devices.json in %APPDATA%\ex5remote.
func TestControllerPortSettingInAppData(t *testing.T) {
	dir := t.TempDir()
	t.Setenv("APPDATA", dir)
	t.Setenv("XDG_CONFIG_HOME", dir)
	t.Setenv("HOME", dir) // macOS: <HOME>/Library/Application Support
	c, err := newController()
	if err != nil {
		t.Fatal(err)
	}
	if c.settings != filepath.Join(cfgDir(t), "ex5remote", "settings.json") || c.listen != "127.0.0.1:17555" || c.adbPort() != 17555 {
		t.Fatal(c.settings, c.listen)
	}
	if _, err := c.setAdbPort("80"); err != errPortRange {
		t.Fatal("port 80 accepted:", err)
	}
	if p, err := c.setAdbPort("18123"); err != nil || p != 18123 || c.listen != "127.0.0.1:18123" {
		t.Fatal(p, err, c.listen)
	}
	b, _ := os.ReadFile(c.settings)
	if strings.Contains(string(b), "address") || !strings.Contains(string(b), "18123") {
		t.Fatal("settings.json:", string(b))
	}
	if _, err := os.Stat(c.path); !os.IsNotExist(err) {
		t.Fatal("changing the port wrote devices.json")
	}
	c2, _ := newController()
	if c2.adbPort() != 18123 {
		t.Fatal("port not kept across starts:", c2.listen)
	}
	c2.cancel = func() {} // a session is open
	if _, err := c2.setAdbPort("18124"); err == nil || c2.adbPort() != 18123 {
		t.Fatal("port changed while connected", err)
	}
}

func TestPortBusyMessage(t *testing.T) {
	ln, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		t.Fatal(err)
	}
	addr := ln.Addr().String()
	_, port, _ := net.SplitHostPort(addr)
	want := "Port " + port + " is in use (an emulator or another ex5remote?). Pick another port in settings."
	if err := checkPortFree(addr); err == nil || err.Error() != want {
		t.Fatal(err)
	}
	ln.Close()
	if err := checkPortFree(addr); err != nil {
		t.Fatal("free port reported busy:", err)
	}
}

func TestConnectRefusesBusyPort(t *testing.T) {
	ln, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		t.Fatal(err)
	}
	defer ln.Close()
	c := newTestController(t, "")
	c.listen = ln.Addr().String()
	c.setPending("tcEXAMPLEADDRESS")
	c.pairSave()
	err = c.connect("T7GA-PF4R", "123456", func(string, string) { t.Error("event after a refused connect") })
	if err == nil || !strings.HasPrefix(err.Error(), "Port ") || !strings.Contains(err.Error(), "is in use") {
		t.Fatal(err)
	}
	if c.busy() {
		t.Fatal("busy after a busy port")
	}
}

func TestAdbShellCmdFollowsPort(t *testing.T) {
	for _, p := range []int{17555, 18000, 65535} {
		want := "adb -s 127.0.0.1:" + strconv.Itoa(p) + " shell"
		if got := adbShellCmd(adbAddr(p)); got != want {
			t.Errorf("got %q want %q", got, want)
		}
	}
}

// cfgDir is where this OS keeps per-user config, for the environment the test set up.
func cfgDir(t *testing.T) string {
	t.Helper()
	d, err := os.UserConfigDir()
	if err != nil {
		t.Fatal(err)
	}
	return d
}
