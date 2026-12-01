package main

import (
	"context"
	"io"
	"net"
	"path/filepath"
	"strings"
	"testing"
	"time"
)

type tcpDialer struct{ addr string }

func (d tcpDialer) DialTCPPort(ctx context.Context, _ uint16) (net.Conn, error) {
	var nd net.Dialer
	return nd.DialContext(ctx, "tcp", d.addr)
}

// fakeGate answers the first line with reply (+ trailing bytes), then echoes if OK.
func fakeGate(t *testing.T, reply, trailing string) string {
	ln, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() { ln.Close() })
	go func() {
		c, err := ln.Accept()
		if err != nil {
			return
		}
		defer c.Close()
		c.SetDeadline(time.Now().Add(5 * time.Second))
		line, _ := readLine(c)
		if line != "123456" {
			return
		}
		c.Write([]byte(reply + "\n" + trailing))
		if reply == "OK" {
			io.Copy(c, c)
		}
	}()
	return ln.Addr().String()
}

func ctx5(t *testing.T) context.Context {
	c, cancel := context.WithTimeout(context.Background(), 5*time.Second)
	t.Cleanup(cancel)
	return c
}

func TestDeviceID(t *testing.T) {
	if got := deviceID("tcEXAMPLEADDRESS"); got != "T7GA-PF4R" {
		t.Fatal(got)
	}
}

func TestNormalize(t *testing.T) {
	if normalizeID("abcd-2345") != "ABCD2345" || normalizeID("ABCD-01") != "" {
		t.Fatal("normalize")
	}
}

func TestConfigRoundTrip(t *testing.T) {
	p := filepath.Join(t.TempDir(), "sub", "devices.json")
	in := map[string]device{"T7GAPF4R": {Address: "tcX"}}
	if err := saveDevices(p, in); err != nil {
		t.Fatal(err)
	}
	out, err := loadDevices(p)
	if err != nil || out["T7GAPF4R"].Address != "tcX" {
		t.Fatal(out, err)
	}
}

func TestReplies(t *testing.T) {
	for r, want := range replyMsg {
		_, err := openGate(ctx5(t), tcpDialer{fakeGate(t, r, "")}, "123456")
		if err == nil || err.Error() != want {
			t.Fatalf("%s: %v", r, err)
		}
	}
}

func TestOKKeepsTrailingAndBridges(t *testing.T) {
	conn, err := openGate(ctx5(t), tcpDialer{fakeGate(t, "OK", "CNXN")}, "123456")
	if err != nil {
		t.Fatal(err)
	}
	defer conn.Close()
	conn.SetDeadline(time.Now().Add(5 * time.Second))
	buf := make([]byte, 4)
	if _, err := io.ReadFull(conn, buf); err != nil || string(buf) != "CNXN" {
		t.Fatal(string(buf), err)
	}
	conn.Write([]byte("ping"))
	if _, err := io.ReadFull(conn, buf); err != nil || string(buf) != "ping" {
		t.Fatal(string(buf), err)
	}
}

func TestReadLineNoOverread(t *testing.T) {
	r := strings.NewReader("OK\nrest")
	if l, _ := readLine(r); l != "OK" || r.Len() != 4 {
		t.Fatal(l, r.Len())
	}
}
