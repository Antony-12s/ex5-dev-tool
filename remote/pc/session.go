package main

import (
	"context"
	"errors"
	"fmt"
	"io"
	"net"
	"os/exec"
	"strings"
	"sync/atomic"
	"time"
)

// adbBin finds the adb client that is asked to connect to the local listener. Tests replace it.
var adbBin = func() (string, bool) {
	p, err := exec.LookPath("adb")
	return p, err == nil
}

// Liveness: the gate connection gets no FIN when the car's tailcat process dies (Remote stopped,
// car asleep, network gone), so the bridge would wait forever. A dialer that can ping the car is
// asked every pingEvery; pingMisses unanswered pings in a row end the session.
var (
	pingEvery   = 10 * time.Second
	pingTimeout = 8 * time.Second
)

const pingMisses = 2

var errCarLost = errors.New("Lost the car: Remote was stopped on the car, or the network dropped.")

// aliver is a dialer that can check the car still answers (tcClient: a tailcat disco ping, no gate traffic).
type aliver interface {
	alive(ctx context.Context) error
}

// session is an open car gate: the local listener exists and the car accepted the code.
type session struct {
	ln     net.Listener
	conn   net.Conn
	alive  func(context.Context) error // nil when the dialer cannot ping the car
	Target string                      // local address adb connects to, e.g. 127.0.0.1:17555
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
	s := &session{ln: ln, conn: conn, Target: ln.Addr().String()}
	if a, ok := d.(aliver); ok {
		s.alive = a.alive
	}
	return s, nil
}

// serve waits for one adb client, then bridges it to the car until either side ends, the car stops
// answering pings (errCarLost) or ctx is cancelled.
// ev gets "adb" (adb connect output) and "attached" (the adb client reached the listener).
func (s *session) serve(ctx context.Context, ev func(state, msg string)) error {
	defer s.ln.Close()
	defer s.conn.Close()
	if p, ok := adbBin(); ok {
		go func() {
			out, _ := exec.Command(p, "connect", s.Target).CombinedOutput()
			ev("adb", strings.TrimSpace(string(out)))
		}()
		// Drop the stale "device" line from `adb devices` once the session is over.
		defer exec.Command(p, "disconnect", s.Target).Run()
	}
	stop := context.AfterFunc(ctx, func() { s.conn.Close(); s.ln.Close() })
	defer stop()

	var lost atomic.Bool
	if s.alive != nil {
		wctx, cancel := context.WithCancel(ctx)
		defer cancel()
		go watchCar(wctx, s.alive, func() {
			lost.Store(true)
			s.conn.Close()
			s.ln.Close()
		})
	}

	// Do not keep the car session open forever if no local adb client shows up.
	if tl, ok := s.ln.(*net.TCPListener); ok {
		tl.SetDeadline(time.Now().Add(60 * time.Second))
	}
	local, err := s.ln.Accept()
	if err != nil {
		switch {
		case ctx.Err() != nil:
			return ctx.Err()
		case lost.Load():
			return errCarLost
		}
		return fmt.Errorf("no adb client connected within 60 seconds")
	}
	s.ln.Close()
	ev("attached", s.Target)
	bridge(local, s.conn)
	if lost.Load() && ctx.Err() == nil {
		return errCarLost
	}
	return nil
}

// watchCar pings every pingEvery and calls onLost once pingMisses pings in a row went unanswered.
func watchCar(ctx context.Context, alive func(context.Context) error, onLost func()) {
	t := time.NewTicker(pingEvery)
	defer t.Stop()
	misses := 0
	for {
		select {
		case <-ctx.Done():
			return
		case <-t.C:
		}
		pctx, cancel := context.WithTimeout(ctx, pingTimeout)
		err := alive(pctx)
		cancel()
		if ctx.Err() != nil {
			return
		}
		if err == nil {
			misses = 0
			continue
		}
		if misses++; misses >= pingMisses {
			onLost()
			return
		}
	}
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
