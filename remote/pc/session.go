package main

import (
	"context"
	"fmt"
	"io"
	"net"
	"os/exec"
	"strings"
	"time"
)

// adbBin finds the adb client that is asked to connect to the local listener. Tests replace it.
var adbBin = func() (string, bool) {
	p, err := exec.LookPath("adb")
	return p, err == nil
}

// session is an open car gate: the local listener exists and the car accepted the code.
type session struct {
	ln     net.Listener
	conn   net.Conn
	Target string // local address adb connects to, e.g. 127.0.0.1:17555
}

// startSession listens on listenAddr first (a busy port fails before the gate is touched), then sends the code.
func startSession(ctx context.Context, d dialer, code, listenAddr string) (*session, error) {
	ln, err := net.Listen("tcp", listenAddr)
	if err != nil {
		return nil, fmt.Errorf("cannot listen on %s: %w (try another port)", listenAddr, err)
	}
	gctx, cancel := context.WithTimeout(ctx, 30*time.Second)
	defer cancel()
	conn, err := openGate(gctx, d, code)
	if err != nil {
		ln.Close()
		return nil, err
	}
	return &session{ln: ln, conn: conn, Target: ln.Addr().String()}, nil
}

// serve waits for one adb client, then bridges it to the car until either side ends or ctx is cancelled.
// ev gets "adb" (adb connect output) and "attached" (the adb client reached the listener).
func (s *session) serve(ctx context.Context, ev func(state, msg string)) error {
	defer s.ln.Close()
	defer s.conn.Close()
	if p, ok := adbBin(); ok {
		go func() {
			out, _ := exec.Command(p, "connect", s.Target).CombinedOutput()
			ev("adb", strings.TrimSpace(string(out)))
		}()
	}
	stop := context.AfterFunc(ctx, func() { s.conn.Close(); s.ln.Close() })
	defer stop()
	// Do not keep the car session open forever if no local adb client shows up.
	if tl, ok := s.ln.(*net.TCPListener); ok {
		tl.SetDeadline(time.Now().Add(60 * time.Second))
	}
	local, err := s.ln.Accept()
	if err != nil {
		if ctx.Err() != nil {
			return ctx.Err()
		}
		return fmt.Errorf("no adb client connected within 60 seconds")
	}
	s.ln.Close()
	ev("attached", s.Target)
	bridge(local, s.conn)
	return nil
}

// bridge copies both ways until either side ends.
func bridge(a, b net.Conn) {
	done := make(chan struct{}, 2)
	cp := func(dst, src net.Conn) { io.Copy(dst, src); done <- struct{}{} }
	go cp(a, b)
	go cp(b, a)
	<-done
	a.Close()
	b.Close()
	<-done
}
