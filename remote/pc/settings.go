package main

import (
	"encoding/json"
	"errors"
	"fmt"
	"net"
	"os"
	"path/filepath"
	"strconv"
	"strings"
)

// defaultAdbPort is the local adb listener port when none is saved (same as the CLI's --port).
const defaultAdbPort = 17555

// settings are this PC's window settings, kept beside devices.json in settings.json.
// They hold no car data.
type settings struct {
	AdbPort int `json:"adbPort,omitempty"`
}

func settingsPath(devicesPath string) string {
	return filepath.Join(filepath.Dir(devicesPath), "settings.json")
}

// loadSettings returns the defaults when the file is missing, broken or holds a bad port.
func loadSettings(path string) settings {
	s := settings{}
	if b, err := os.ReadFile(path); err == nil {
		json.Unmarshal(b, &s)
	}
	if !portInRange(s.AdbPort) {
		s.AdbPort = defaultAdbPort
	}
	return s
}

func saveSettings(path string, s settings) error {
	if err := os.MkdirAll(filepath.Dir(path), 0o700); err != nil {
		return err
	}
	b, _ := json.MarshalIndent(s, "", "  ")
	return os.WriteFile(path, b, 0o600)
}

func portInRange(p int) bool { return p >= 1024 && p <= 65535 }

var errPortRange = errors.New("The port must be a number from 1024 to 65535")

// parsePort reads a port typed by the user.
func parsePort(s string) (int, error) {
	p, err := strconv.Atoi(strings.TrimSpace(s))
	if err != nil || !portInRange(p) {
		return 0, errPortRange
	}
	return p, nil
}

func adbAddr(port int) string { return net.JoinHostPort("127.0.0.1", strconv.Itoa(port)) }

// adbShellCmd is the command shown in the window for a session target.
func adbShellCmd(target string) string { return "adb -s " + target + " shell" }

// checkPortFree tries to listen on addr and closes it again; a busy port gets a plain message.
func checkPortFree(addr string) error {
	ln, err := net.Listen("tcp", addr)
	if err != nil {
		return portBusyError(addr)
	}
	ln.Close()
	return nil
}

func portBusyError(addr string) error {
	_, port, _ := net.SplitHostPort(addr)
	return fmt.Errorf("Port %s is in use (an emulator or another ex5remote?). Pick another port in settings.", port)
}
