package main

import (
	"errors"
	"path/filepath"
	"testing"
)

func seed(t *testing.T) string {
	t.Helper()
	p := filepath.Join(t.TempDir(), "devices.json")
	if _, _, err := addDevice(p, "tcEXAMPLEADDRESS", "EX5 1"); err != nil {
		t.Fatal(err)
	}
	if _, _, err := addDevice(p, "tcSECONDADDRESS1", "EX5 2"); err != nil {
		t.Fatal(err)
	}
	return p
}

func TestRenameDevice(t *testing.T) {
	p := seed(t)
	if err := renameDevice(p, "T7GAPF4R", "  Daily car  "); err != nil {
		t.Fatal(err)
	}
	m, _ := loadDevices(p)
	if m["T7GAPF4R"].Name != "Daily car" || m["T7GAPF4R"].Address != "tcEXAMPLEADDRESS" {
		t.Fatal(m["T7GAPF4R"])
	}
	if len(m) != 2 {
		t.Fatal("other cars changed", m)
	}
}

func TestRenameRejectsBadInput(t *testing.T) {
	p := seed(t)
	for name, id := range map[string]string{"": "T7GAPF4R", "   ": "T7GAPF4R", "x": "ZZZZZZZZ", "this name is much too long for it": "T7GAPF4R"} {
		if renameDevice(p, id, name) == nil {
			t.Fatalf("accepted name %q for %s", name, id)
		}
	}
	m, _ := loadDevices(p)
	if m["T7GAPF4R"].Name != "EX5 1" {
		t.Fatal("name changed by a rejected rename")
	}
}

func TestRemoveDevice(t *testing.T) {
	p := seed(t)
	if err := removeDevice(p, "T7GAPF4R"); err != nil {
		t.Fatal(err)
	}
	m, _ := loadDevices(p)
	if _, ok := m["T7GAPF4R"]; ok || len(m) != 1 {
		t.Fatal(m)
	}
	if err := removeDevice(p, "T7GAPF4R"); err == nil {
		t.Fatal("removing a missing car did not fail")
	}
}

func TestControllerRefusesDeleteWhileConnected(t *testing.T) {
	p := seed(t)
	c := &controller{path: p, cancel: func() {}}
	if err := c.remove("T7GA-PF4R"); err == nil || errors.Is(err, nil) {
		t.Fatal("deleted while a session is open")
	}
	if m, _ := loadDevices(p); len(m) != 2 {
		t.Fatal("car removed while connected")
	}
	c.cancel = nil
	if err := c.remove("T7GA-PF4R"); err != nil {
		t.Fatal(err)
	}
}
