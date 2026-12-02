package main

import (
	"io"
	"net"
	"path/filepath"
	"testing"
	"time"
)

func noAdb(t *testing.T) {
	t.Helper()
	orig := adbBin
	adbBin = func() (string, bool) { return "", false }
	t.Cleanup(func() { adbBin = orig })
}

func TestSessionBridgesAfterGate(t *testing.T) {
	noAdb(t)
	s, err := startSession(ctx5(t), tcpDialer{fakeGate(t, "OK", "")}, "123456", "127.0.0.1:0")
	if err != nil {
		t.Fatal(err)
	}
	events := make(chan string, 8)
	done := make(chan error, 1)
	go func() { done <- s.serve(ctx5(t), func(state, _ string) { events <- state }) }()

	c, err := net.Dial("tcp", s.Target)
	if err != nil {
		t.Fatal(err)
	}
	defer c.Close()
	c.SetDeadline(time.Now().Add(5 * time.Second))
	c.Write([]byte("ping"))
	buf := make([]byte, 4)
	if _, err := io.ReadFull(c, buf); err != nil || string(buf) != "ping" {
		t.Fatal(string(buf), err)
	}
	c.Close()
	select {
	case <-done:
	case <-time.After(5 * time.Second):
		t.Fatal("serve did not return after the client closed")
	}
	if e := <-events; e != "attached" {
		t.Fatalf("first event %q, want attached", e)
	}
}

func TestStartSessionWrongCode(t *testing.T) {
	noAdb(t)
	_, err := startSession(ctx5(t), tcpDialer{fakeGate(t, "NO", "")}, "123456", "127.0.0.1:0")
	if err == nil || err.Error() != "Wrong code" {
		t.Fatal(err)
	}
}

func TestStartSessionBusyPort(t *testing.T) {
	noAdb(t)
	ln, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		t.Fatal(err)
	}
	defer ln.Close()
	_, err = startSession(ctx5(t), tcpDialer{fakeGate(t, "OK", "")}, "123456", ln.Addr().String())
	if err == nil {
		t.Fatal("busy port accepted")
	}
}

func TestAddDeviceOnce(t *testing.T) {
	p := filepath.Join(t.TempDir(), "devices.json")
	id, dup, err := addDevice(p, "tcEXAMPLEADDRESS", "EX5 1")
	if err != nil || dup || id != "T7GA-PF4R" {
		t.Fatal(id, dup, err)
	}
	_, dup, err = addDevice(p, "tcEXAMPLEADDRESS", "EX5 2")
	if err != nil || !dup {
		t.Fatal("second pair not detected as duplicate", dup, err)
	}
	m, _ := loadDevices(p)
	if len(m) != 1 || m["T7GAPF4R"].Name != "EX5 1" {
		t.Fatal(m)
	}
}
