package main

import (
	"net"
	"strconv"
	"testing"
	"time"

	"gioui.org/io/key"
)

// freePort returns a port nothing listens on right now.
func freePort(t *testing.T) int {
	t.Helper()
	ln, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		t.Fatal(err)
	}
	defer ln.Close()
	return ln.Addr().(*net.TCPAddr).Port
}

func TestUICopyCommandOnlyWhenAttached(t *testing.T) {
	noAdb(t)
	h := newHarness(t, fakeGate(t, "OK", ""), "tcEXAMPLEADDRESS")
	port := freePort(t)
	if _, err := h.u.ctl.setAdbPort(strconv.Itoa(port)); err != nil {
		t.Fatal(err)
	}
	want := "adb -s 127.0.0.1:" + strconv.Itoa(port) + " shell"
	if h.u.cmdDrawn != "" {
		t.Fatal("command shown while idle:", h.u.cmdDrawn)
	}
	h.typ("123456")
	h.click(&h.u.connect)
	h.settle("gate", func() bool { return h.u.flow == 2 })
	h.click(&h.u.copyBtn)
	if _, _, ok := h.r.WriteClipboard(); ok || h.u.cmdDrawn != "" {
		t.Fatal("command shown or copied before adb attached")
	}
	c, err := net.Dial("tcp", h.u.target)
	if err != nil {
		t.Fatal(err)
	}
	defer c.Close()
	h.settle("attached", func() bool { return h.u.flow == 3 })
	h.frame(300 * time.Millisecond)
	if h.u.cmdDrawn != want {
		t.Fatalf("drawn %q want %q", h.u.cmdDrawn, want)
	}
	h.click(&h.u.copyBtn)
	mime, data, ok := h.r.WriteClipboard()
	if !ok || mime != "application/text" || string(data) != want {
		t.Fatal(ok, mime, string(data))
	}
	if h.u.copied.t0.IsZero() {
		t.Fatal("no Copied state")
	}
	h.frame(100 * time.Millisecond)
	shot(h, "portcmd_connected_copied")
	h.frame(1600 * time.Millisecond)
	if h.now.Sub(h.u.copied.t0) < h.u.copied.dur {
		t.Fatal("Copied did not go back to Copy")
	}
	shot(h, "portcmd_connected")
	// The port cannot change under a live session.
	if _, err := h.u.ctl.setAdbPort("18001"); err == nil {
		t.Fatal("port changed while connected")
	}
	h.click(&h.u.connect)
	h.settle("ended", func() bool { return !h.u.busy })
	h.frame(16 * time.Millisecond)
	if h.u.cmdDrawn != "" {
		t.Fatal("command still shown after disconnect")
	}
}

func TestUIPortDialogValidatesAndSaves(t *testing.T) {
	h := newHarness(t, "", "tcEXAMPLEADDRESS")
	h.u.ctl.listen = adbAddr(defaultAdbPort)
	r := h.u.rows["T7GA-PF4R"]
	h.click(&r.gear)
	h.click(&h.u.menu.port)
	if h.u.modal.kind != modalPort || h.u.port.ed.Text() != "17555" {
		t.Fatal("port dialog not open")
	}
	h.u.port.ed.SetText("80")
	h.key(key.NameReturn, 0)
	if h.u.port.note.kind != "err" || h.u.port.note.text != errPortRange.Error() || h.u.modal.closing {
		t.Fatal(h.u.port.note)
	}
	h.frame(250 * time.Millisecond)
	shot(h, "portcmd_settings_error")
	h.u.port.ed.SetText("18555")
	h.frame(16 * time.Millisecond)
	h.frame(250 * time.Millisecond)
	shot(h, "portcmd_settings")
	h.click(&h.u.port.save)
	if h.u.ctl.adbPort() != 18555 || h.u.msg.text != "Local ADB port set to 18555." {
		t.Fatal(h.u.ctl.listen, h.u.msg)
	}
	h.frame(300 * time.Millisecond)
	if h.u.modal.kind != modalNone {
		t.Fatal("dialog left open")
	}
	// Reopening shows the saved port; Escape cancels.
	h.click(&r.gear)
	h.click(&h.u.menu.port)
	if h.u.port.ed.Text() != "18555" {
		t.Fatal(h.u.port.ed.Text())
	}
	h.key(key.NameEscape, 0)
	h.frame(300 * time.Millisecond)
	if h.u.modal.kind != modalNone {
		t.Fatal("Escape did not close")
	}
}

func TestUIBusyPortMessage(t *testing.T) {
	noAdb(t)
	ln, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		t.Fatal(err)
	}
	defer ln.Close()
	h := newHarness(t, fakeGate(t, "OK", ""), "tcEXAMPLEADDRESS")
	h.u.ctl.listen = ln.Addr().String()
	h.typ("123456")
	h.click(&h.u.connect)
	_, port, _ := net.SplitHostPort(ln.Addr().String())
	want := "Port " + port + " is in use (an emulator or another ex5remote?). Pick another port in settings."
	if h.u.busy || h.u.msg.kind != "err" || h.u.msg.text != want {
		t.Fatal(h.u.busy, h.u.msg)
	}
	h.frame(700 * time.Millisecond)
	shot(h, "portcmd_busy")
}
