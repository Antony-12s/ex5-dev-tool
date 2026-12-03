package main

import (
	"context"
	"errors"
	"io"
	"net"
	"sync/atomic"
	"testing"
	"time"
)

// liveDialer is a tcpDialer whose car answers liveness pings while answer is true.
type liveDialer struct {
	tcpDialer
	answer *atomic.Bool
	pings  *atomic.Int32
}

func (d liveDialer) alive(ctx context.Context) error {
	d.pings.Add(1)
	if d.answer.Load() {
		return nil
	}
	<-ctx.Done()
	return ctx.Err()
}

func newLiveDialer(t *testing.T, answer bool) liveDialer {
	d := liveDialer{tcpDialer{fakeGate(t, "OK", "")}, new(atomic.Bool), new(atomic.Int32)}
	d.answer.Store(answer)
	return d
}

// fastPings makes the watchdog ping every 10 ms with a 20 ms timeout.
func fastPings(t *testing.T) {
	t.Helper()
	every, timeout := pingEvery, pingTimeout
	pingEvery, pingTimeout = 10*time.Millisecond, 20*time.Millisecond
	t.Cleanup(func() { pingEvery, pingTimeout = every, timeout })
}

func serveAsync(t *testing.T, s *session) <-chan error {
	done := make(chan error, 1)
	go func() { done <- s.serve(ctx5(t), func(string, string) {}) }()
	return done
}

func waitServe(t *testing.T, done <-chan error) error {
	t.Helper()
	select {
	case err := <-done:
		return err
	case <-time.After(3 * time.Second):
		t.Fatal("serve did not return")
		return nil
	}
}

func TestSessionEndsWhenCarStopsAnswering(t *testing.T) {
	noAdb(t)
	fastPings(t)
	d := newLiveDialer(t, true)
	s, err := startSession(ctx5(t), d, "123456", "127.0.0.1:0")
	if err != nil {
		t.Fatal(err)
	}
	done := serveAsync(t, s)
	c, err := net.Dial("tcp", s.Target)
	if err != nil {
		t.Fatal(err)
	}
	defer c.Close()
	c.SetDeadline(time.Now().Add(3 * time.Second))
	c.Write([]byte("ping"))
	buf := make([]byte, 4)
	if _, err := io.ReadFull(c, buf); err != nil {
		t.Fatal(err)
	}

	d.answer.Store(false) // the car's Remote was stopped: no FIN, the pings just go unanswered
	if err := waitServe(t, done); !errors.Is(err, errCarLost) {
		t.Fatalf("serve returned %v, want errCarLost", err)
	}
	if _, err := c.Read(buf); err == nil {
		t.Fatal("local adb connection still open after the car was lost")
	}
}

func TestSessionLostBeforeAdbAttaches(t *testing.T) {
	noAdb(t)
	fastPings(t)
	s, err := startSession(ctx5(t), newLiveDialer(t, false), "123456", "127.0.0.1:0")
	if err != nil {
		t.Fatal(err)
	}
	if err := waitServe(t, serveAsync(t, s)); !errors.Is(err, errCarLost) {
		t.Fatalf("serve returned %v, want errCarLost", err)
	}
}

func TestSessionStaysWhileCarAnswers(t *testing.T) {
	noAdb(t)
	fastPings(t)
	d := newLiveDialer(t, true)
	s, err := startSession(ctx5(t), d, "123456", "127.0.0.1:0")
	if err != nil {
		t.Fatal(err)
	}
	done := serveAsync(t, s)
	c, err := net.Dial("tcp", s.Target)
	if err != nil {
		t.Fatal(err)
	}
	time.Sleep(150 * time.Millisecond)
	if d.pings.Load() < 3 {
		t.Fatalf("only %d pings in 150 ms", d.pings.Load())
	}
	c.SetDeadline(time.Now().Add(3 * time.Second))
	c.Write([]byte("ping"))
	buf := make([]byte, 4)
	if _, err := io.ReadFull(c, buf); err != nil || string(buf) != "ping" {
		t.Fatal("bridge broken while the car answers", string(buf), err)
	}
	c.Close()
	if err := waitServe(t, done); err != nil {
		t.Fatalf("serve returned %v after the adb client left, want nil", err)
	}
}

func TestOneMissedPingDoesNotEndSession(t *testing.T) {
	fails := 0
	alive := func(ctx context.Context) error {
		fails++
		if fails == 1 {
			return errors.New("lost one")
		}
		return nil
	}
	ctx, cancel := context.WithCancel(context.Background())
	lost := make(chan struct{})
	every := pingEvery
	pingEvery = time.Millisecond
	t.Cleanup(func() { pingEvery = every })
	go watchCar(ctx, alive, func() { close(lost) })
	select {
	case <-lost:
		t.Fatal("one missed ping ended the session")
	case <-time.After(50 * time.Millisecond):
	}
	cancel()
}
