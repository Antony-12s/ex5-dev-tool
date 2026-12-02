package main

import (
	"image"
	"image/color"
	"io"
	"net"
	"os"
	"path/filepath"
	"testing"
	"time"
)

func newTestController(t *testing.T, gate string) *controller {
	t.Helper()
	return &controller{
		path:   filepath.Join(t.TempDir(), "devices.json"),
		listen: "127.0.0.1:0",
		dial:   func(string) dialer { return tcpDialer{gate} },
	}
}

func TestControllerPairFlow(t *testing.T) {
	c := newTestController(t, "")
	if _, err := c.setPending("not an address"); err == nil {
		t.Fatal("bad address accepted")
	}
	if _, _, err := c.pairSave(); err == nil {
		t.Fatal("paired with nothing pending")
	}
	id, err := c.setPending("  tcEXAMPLEADDRESS \n")
	if err != nil || id != "T7GA-PF4R" {
		t.Fatal(id, err)
	}
	id, dup, err := c.pairSave()
	if err != nil || dup || id != "T7GA-PF4R" {
		t.Fatal(id, dup, err)
	}
	if _, _, err := c.pairSave(); err == nil {
		t.Fatal("pending address kept after Pair")
	}
	c.setPending("tcEXAMPLEADDRESS")
	if id, dup, _ = c.pairSave(); !dup || id != "T7GA-PF4R" {
		t.Fatal("duplicate not reported", id, dup)
	}
	c.setPending("tcSECONDADDRESS1")
	c.pairSave()
	cars, err := c.cars()
	if err != nil || len(cars) != 2 {
		t.Fatal(cars, err)
	}
	names := map[string]string{}
	for _, car := range cars {
		names[car.ID] = car.Name
	}
	if names["T7GA-PF4R"] != "EX5 1" || len(names) != 2 {
		t.Fatal(names)
	}
	for id, n := range names {
		if id != "T7GA-PF4R" && n != "EX5 2" {
			t.Fatal("second car name", n)
		}
	}
}

func TestControllerNameSkipsUsed(t *testing.T) {
	m := map[string]device{"A": {Name: "EX5 2"}}
	if n := nextName(m); n != "EX5 3" {
		t.Fatal(n)
	}
	if n := nextName(map[string]device{}); n != "EX5 1" {
		t.Fatal(n)
	}
}

func TestControllerClearPending(t *testing.T) {
	c := newTestController(t, "")
	c.setPending("tcEXAMPLEADDRESS")
	c.clearPending()
	if _, _, err := c.pairSave(); err == nil {
		t.Fatal("cleared address was paired")
	}
}

func TestControllerReadQR(t *testing.T) {
	c := newTestController(t, "")
	img, err := decodeImage(qrPNG(t, "tcEXAMPLEADDRESS"))
	if err != nil {
		t.Fatal(err)
	}
	if id, err := c.readQR(img); err != nil || id != "T7GA-PF4R" {
		t.Fatal(id, err)
	}
	// A QR that holds something else is refused and drops the pending address.
	other, _ := decodeImage(qrPNG(t, "https://example.com"))
	if _, err := c.readQR(other); err != errNotAddress {
		t.Fatal(err)
	}
	if _, _, err := c.pairSave(); err == nil {
		t.Fatal("a refused QR left an address pending")
	}
}

func TestFirstImagePicksTheImage(t *testing.T) {
	dir := t.TempDir()
	txt := filepath.Join(dir, "notes.txt")
	png := filepath.Join(dir, "qr.png")
	os.WriteFile(txt, []byte("hello"), 0o600)
	os.WriteFile(png, qrPNG(t, "tcEXAMPLEADDRESS"), 0o600)
	img, err := firstImage([]string{dir, txt, png})
	if err != nil {
		t.Fatal(err)
	}
	if a, err := qrAddress(img); err != nil || a != "tcEXAMPLEADDRESS" {
		t.Fatal(a, err)
	}
	if _, err := firstImage([]string{txt}); err != errNotImage {
		t.Fatal(err)
	}
	if _, err := firstImage([]string{filepath.Join(dir, "missing.png")}); err == nil {
		t.Fatal("missing file accepted")
	}
}

type event2 struct{ state, msg string }

func collect(c chan event2) func(state, msg string) {
	return func(state, msg string) { c <- event2{state, msg} }
}

func next(t *testing.T, c chan event2) event2 {
	t.Helper()
	select {
	case e := <-c:
		return e
	case <-time.After(5 * time.Second):
		t.Fatal("no event")
	}
	return event2{}
}

func TestControllerConnectValidates(t *testing.T) {
	c := newTestController(t, "")
	c.setPending("tcEXAMPLEADDRESS")
	c.pairSave()
	for _, tc := range [][2]string{{"bad", "123456"}, {"T7GA-PF4R", "12345"}, {"T7GA-PF4R", "12345a"}, {"AAAA-AAAA", "123456"}} {
		if err := c.connect(tc[0], tc[1], func(string, string) {}); err == nil {
			t.Fatal("accepted", tc)
		}
	}
	if c.busy() {
		t.Fatal("busy after refused connects")
	}
}

func TestControllerConnectWrongCode(t *testing.T) {
	noAdb(t)
	c := newTestController(t, fakeGate(t, "NO", ""))
	c.setPending("tcEXAMPLEADDRESS")
	c.pairSave()
	ev := make(chan event2, 8)
	if err := c.connect("T7GA-PF4R", "123456", collect(ev)); err != nil {
		t.Fatal(err)
	}
	if e := next(t, ev); e.state != "error" || e.msg != "Wrong code" {
		t.Fatal(e)
	}
	if c.busy() {
		t.Fatal("still busy after a refused code")
	}
}

func TestControllerConnectBridgesAndDisconnects(t *testing.T) {
	noAdb(t)
	c := newTestController(t, fakeGate(t, "OK", ""))
	c.setPending("tcEXAMPLEADDRESS")
	c.pairSave()
	ev := make(chan event2, 8)
	if err := c.connect("T7GA-PF4R", "123456", collect(ev)); err != nil {
		t.Fatal(err)
	}
	if err := c.connect("T7GA-PF4R", "123456", collect(ev)); err == nil {
		t.Fatal("second session started")
	}
	gate := next(t, ev)
	if gate.state != "gate" {
		t.Fatal(gate)
	}
	if err := c.remove("T7GA-PF4R"); err == nil {
		t.Fatal("deleted while connected")
	}
	conn, err := net.Dial("tcp", gate.msg)
	if err != nil {
		t.Fatal(err)
	}
	defer conn.Close()
	if e := next(t, ev); e.state != "attached" {
		t.Fatal(e)
	}
	conn.SetDeadline(time.Now().Add(5 * time.Second))
	conn.Write([]byte("ping"))
	buf := make([]byte, 4)
	if _, err := io.ReadFull(conn, buf); err != nil || string(buf) != "ping" {
		t.Fatal(string(buf), err)
	}
	c.disconnect()
	if e := next(t, ev); e.state != "ended" || e.msg != "" {
		t.Fatal(e)
	}
	if c.busy() {
		t.Fatal("busy after disconnect")
	}
	if err := c.remove("T7GA-PF4R"); err != nil {
		t.Fatal(err)
	}
}

func TestControllerRename(t *testing.T) {
	c := newTestController(t, "")
	c.setPending("tcEXAMPLEADDRESS")
	c.pairSave()
	if err := c.rename("T7GA-PF4R", "  "); err == nil {
		t.Fatal("blank name accepted")
	}
	if err := c.rename("T7GA-PF4R", "Daily car"); err != nil {
		t.Fatal(err)
	}
	cars, _ := c.cars()
	if len(cars) != 1 || cars[0].Name != "Daily car" {
		t.Fatal(cars)
	}
}

// solid is used to check that clipboard bitmaps decode opaque.
func solid(img image.Image, x, y int) color.RGBA {
	r, g, b, a := img.At(x, y).RGBA()
	return color.RGBA{uint8(r >> 8), uint8(g >> 8), uint8(b >> 8), uint8(a >> 8)}
}
