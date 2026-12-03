package main

import (
	"image"
	"io"
	"net"
	"os"
	"path/filepath"
	"strings"
	"testing"
	"time"

	"gioui.org/app"
	"gioui.org/io/input"
	"gioui.org/io/key"
	"gioui.org/io/transfer"
	"gioui.org/layout"
	"gioui.org/op"
	"gioui.org/unit"
)

// These tests drive the real window code (layout, events, motion state) without a window: an
// input.Router stands in for the OS, and frames run at chosen times. gui_shots_windows_test.go
// renders chosen frames to PNG when EX5_SHOTS names a folder.

type fakeNative struct{ img image.Image }

func (*fakeNative) attach(*app.Window, app.ViewEvent, func([]string)) error { return nil }
func (f *fakeNative) clipImage() (image.Image, error)                       { return f.img, nil }

type harness struct {
	t   *testing.T
	u   *ui
	nat *fakeNative
	r   input.Router
	ops op.Ops
	now time.Time
}

// shot renders the last frame to EX5_SHOTS/<name>.png (Windows only; a no-op elsewhere).
var shot = func(h *harness, name string) {}

func newHarness(t *testing.T, gate string, cars ...string) *harness {
	t.Helper()
	c := newTestController(t, gate)
	for _, a := range cars {
		c.setPending(a)
		if _, _, err := c.pairSave(); err != nil {
			t.Fatal(err)
		}
	}
	nat := &fakeNative{}
	h := &harness{t: t, nat: nat, now: time.Date(2026, 12, 2, 12, 0, 0, 0, time.UTC)}
	h.u = newUI(c, nat, func() {})
	h.frame(0)
	h.frame(16 * time.Millisecond)
	return h
}

func (h *harness) frame(d time.Duration) {
	h.now = h.now.Add(d)
	h.ops.Reset()
	gtx := layout.Context{
		Ops:         &h.ops,
		Now:         h.now,
		Metric:      unit.Metric{PxPerDp: 1.25, PxPerSp: 1.25},
		Constraints: layout.Exact(image.Pt(1025, 675)),
		Source:      h.r.Source(),
	}
	h.u.drain(gtx)
	h.u.frame(gtx)
	h.r.Frame(&h.ops)
}

// settle runs frames until cond holds (background work posts its results).
func (h *harness) settle(what string, cond func() bool) {
	h.t.Helper()
	end := time.Now().Add(5 * time.Second)
	for !cond() {
		if time.Now().After(end) {
			h.t.Fatal("timed out waiting for", what)
		}
		time.Sleep(5 * time.Millisecond)
		h.frame(16 * time.Millisecond)
	}
}

func (h *harness) key(name key.Name, mods key.Modifiers) {
	h.r.Queue(key.Event{Name: name, Modifiers: mods, State: key.Press}, key.Event{Name: name, Modifiers: mods, State: key.Release})
	h.frame(16 * time.Millisecond)
}

func (h *harness) typ(s string) {
	for _, c := range s {
		h.r.Queue(key.EditEvent{Text: string(c)})
		h.frame(16 * time.Millisecond)
	}
}

// pasteText answers the clipboard read the window asked for (check ClipboardRequested first;
// reading it clears the flag).
func (h *harness) pasteText(s string) {
	h.r.Queue(transfer.DataEvent{Type: "application/text", Open: func() io.ReadCloser { return io.NopCloser(strings.NewReader(s)) }})
	h.frame(16 * time.Millisecond)
	h.frame(16 * time.Millisecond)
}

func (h *harness) click(c interface{ Click() }) {
	c.Click()
	h.frame(16 * time.Millisecond)
	h.frame(16 * time.Millisecond)
}

func TestUIEmptyStateAndPairByDrop(t *testing.T) {
	h := newHarness(t, "")
	shot(h, "gio_t_empty")
	png := filepath.Join(t.TempDir(), "qr.png")
	if err := os.WriteFile(png, qrPNG(t, "tcEXAMPLEADDRESS"), 0o600); err != nil {
		t.Fatal(err)
	}
	h.u.onDrop([]string{png})
	h.frame(16 * time.Millisecond)
	if h.u.modal.kind != modalPair {
		t.Fatal("a drop did not open the Pair dialog")
	}
	h.frame(90 * time.Millisecond)
	shot(h, "gio_t_modal_opening") // fade + scale in progress
	h.settle("QR read", func() bool { return h.u.pair.id == "T7GA-PF4R" })
	h.frame(60 * time.Millisecond)
	shot(h, "gio_t_id_fill") // ID boxes staggering in
	h.frame(400 * time.Millisecond)
	shot(h, "gio_t_pair_ready")
	h.key(key.NameReturn, 0)
	h.settle("dialog closed", func() bool { return h.u.modal.kind == modalNone })
	if len(h.u.cars) != 1 || h.u.sel != "T7GA-PF4R" || h.u.msg.text != "Paired T7GA-PF4R" {
		t.Fatal(h.u.cars, h.u.sel, h.u.msg)
	}
	if h.u.rows["T7GA-PF4R"].enter.t0.IsZero() {
		t.Fatal("new row did not slide in")
	}
	// The same QR again is reported as a duplicate.
	h.u.onDrop([]string{png})
	h.frame(16 * time.Millisecond)
	h.settle("QR read", func() bool { return h.u.pair.id == "T7GA-PF4R" && !h.u.pair.reading })
	h.key(key.NameReturn, 0)
	h.settle("dialog closed", func() bool { return h.u.modal.kind == modalNone })
	if h.u.msg.text != "Already paired: T7GA-PF4R" || len(h.u.cars) != 1 {
		t.Fatal(h.u.msg, h.u.cars)
	}
}

func TestUIPasteImageThenTextInPairDialog(t *testing.T) {
	h := newHarness(t, "")
	qr, err := decodeImage(qrPNG(t, "tcSECONDADDRESS1"))
	if err != nil {
		t.Fatal(err)
	}
	h.nat.img = qr
	h.click(&h.u.pairBtn)
	h.key("V", key.ModShortcut)
	h.settle("pasted picture read", func() bool { return h.u.pair.id == deviceID("tcSECONDADDRESS1") })
	if !h.u.pair.fromQR {
		t.Fatal("not marked as read from QR")
	}
	// No picture on the clipboard: Ctrl+V pastes text into the masked field instead.
	h.nat.img = nil
	h.key("V", key.ModShortcut)
	h.settle("clipboard text asked", func() bool { return h.r.ClipboardRequested() })
	h.pasteText("tcEXAMPLEADDRESS")
	if h.u.pair.addr.Text() != "tcEXAMPLEADDRESS" || h.u.pair.id != "T7GA-PF4R" || h.u.pair.fromQR {
		t.Fatal(h.u.pair.addr.Text(), h.u.pair.id)
	}
	shot(h, "gio_t_masked_address")
	// Escape cancels and forgets the address.
	h.key(key.NameEscape, 0)
	h.frame(300 * time.Millisecond)
	if h.u.modal.kind != modalNone || h.u.pair.addr.Text() != "" {
		t.Fatal("Escape did not cancel")
	}
	if _, _, err := h.u.ctl.pairSave(); err == nil {
		t.Fatal("cancelled address still pending")
	}
}

func TestUICodeEntryKeysPasteAndMotion(t *testing.T) {
	h := newHarness(t, "", "tcEXAMPLEADDRESS")
	if !h.r.Source().Focused(&h.u.code) {
		t.Fatal("code boxes not focused at start")
	}
	h.typ("12a3")
	if v := h.u.code.value(); v != "123" {
		t.Fatal("letters must be ignored:", v)
	}
	h.frame(84 * time.Millisecond)
	shot(h, "gio_t_digit_pop")
	h.key(key.NameDeleteBackward, 0) // box 4 is empty: go back and clear box 3
	if v := h.u.code.value(); v != "12" || h.u.code.cur != 2 {
		t.Fatal(v, h.u.code.cur)
	}
	h.key("V", key.ModShortcut)
	if !h.r.ClipboardRequested() {
		t.Fatal("Ctrl+V did not read the clipboard")
	}
	h.pasteText("code: 987 654")
	if v := h.u.code.value(); v != "987654" {
		t.Fatal("paste of 6 digits:", v)
	}
	if h.u.code.wave.t0.IsZero() {
		t.Fatal("no wave on the 6th digit")
	}
	h.frame(300 * time.Millisecond)
	shot(h, "gio_t_wave")
}

func TestUIWrongCodeShakesAndClears(t *testing.T) {
	noAdb(t)
	h := newHarness(t, fakeGate(t, "NO", ""), "tcEXAMPLEADDRESS")
	h.typ("123456")
	h.key(key.NameReturn, 0)
	if !h.u.busy || h.u.flow != 0 {
		t.Fatal("Enter did not connect")
	}
	h.settle("refusal", func() bool { return !h.u.busy })
	if h.u.bad != 2 || h.u.msg.kind != "err" || !strings.HasPrefix(h.u.msg.text, "Wrong code.") {
		t.Fatal(h.u.bad, h.u.msg)
	}
	if h.u.code.shake.t0.IsZero() || h.u.code.value() != "123456" {
		t.Fatal("no shake, or boxes cleared before the red flash")
	}
	h.frame(80 * time.Millisecond)
	shot(h, "gio_t_wrong_code_shake")
	h.frame(700 * time.Millisecond)
	if h.u.code.value() != "" || h.u.code.cur != 0 {
		t.Fatal("boxes not cleared after a wrong code:", h.u.code.value())
	}
	shot(h, "gio_t_wrong_code")
	// Typing again clears the red node and the error.
	h.typ("1")
	if h.u.bad != -1 || h.u.msg.kind != "" {
		t.Fatal(h.u.bad, h.u.msg)
	}
}

func TestUIConnectThenDisconnect(t *testing.T) {
	noAdb(t)
	h := newHarness(t, fakeGate(t, "OK", ""), "tcEXAMPLEADDRESS", "tcSECONDADDRESS1")
	h.typ("123456")
	h.click(&h.u.connect)
	h.settle("gate", func() bool { return h.u.flow == 2 })
	shot(h, "gio_t_gate_open")
	// Switching car is refused while connected.
	for id, r := range h.u.rows {
		if id != h.u.sel {
			h.click(&r.click)
		}
	}
	if h.u.msg.text != "Disconnect before switching car" {
		t.Fatal(h.u.msg)
	}
	h.click(&h.u.connect) // now "Disconnect"
	h.settle("ended", func() bool { return !h.u.busy })
	if h.u.msg.text != "Session ended." || h.u.flow != -1 {
		t.Fatal(h.u.msg, h.u.flow)
	}
}

func TestUIMenuRenameAndDeleteDefaultsToCancel(t *testing.T) {
	h := newHarness(t, "", "tcEXAMPLEADDRESS")
	r := h.u.rows["T7GA-PF4R"]
	h.click(&r.gear)
	if !h.u.menu.open {
		t.Fatal("gear did not open the menu")
	}
	h.frame(200 * time.Millisecond)
	shot(h, "gio_t_menu")
	h.click(&h.u.menu.rename)
	if h.u.modal.kind != modalRename || h.u.ren.ed.Text() != "EX5 1" {
		t.Fatal("rename dialog", h.u.modal.kind, h.u.ren.ed.Text())
	}
	h.u.ren.ed.SetText("   ")
	h.key(key.NameReturn, 0) // blank: Save is disabled and Enter does nothing
	if cars, _ := h.u.ctl.cars(); cars[0].Name != "EX5 1" || h.u.modal.closing {
		t.Fatal("blank name saved")
	}
	h.u.ren.ed.SetText("Daily car")
	h.key(key.NameReturn, 0)
	if cars, _ := h.u.ctl.cars(); cars[0].Name != "Daily car" {
		t.Fatal("rename not saved", cars)
	}
	h.frame(300 * time.Millisecond)

	for _, k := range []key.Name{key.NameReturn, key.NameEscape} {
		h.click(&r.gear)
		h.click(&h.u.menu.del)
		if h.u.modal.kind != modalDelete {
			t.Fatal("delete dialog not open")
		}
		if !h.r.Source().Focused(&h.u.del.cancel) {
			t.Fatal("Cancel is not the default button")
		}
		h.frame(250 * time.Millisecond)
		shot(h, "gio_t_delete_confirm")
		h.key(k, 0)
		h.frame(300 * time.Millisecond)
		if cars, _ := h.u.ctl.cars(); len(cars) != 1 || h.u.modal.kind != modalNone {
			t.Fatalf("%s deleted the car or left the dialog open", k)
		}
	}
	h.click(&r.gear)
	h.click(&h.u.menu.del)
	h.click(&h.u.del.del)
	if cars, _ := h.u.ctl.cars(); len(cars) != 0 {
		t.Fatal("Delete did not delete")
	}
}

func TestUIOpenTerminalOnlyWhenAttached(t *testing.T) {
	noAdb(t)
	var calls []string
	fail := error(nil)
	orig := launchTerm
	launchTerm = func(target string) error { calls = append(calls, target); return fail }
	t.Cleanup(func() { launchTerm = orig })

	h := newHarness(t, fakeGate(t, "OK", ""), "tcEXAMPLEADDRESS")
	h.click(&h.u.term) // idle: no button, nothing happens
	h.typ("123456")
	h.click(&h.u.connect)
	h.settle("gate", func() bool { return h.u.flow == 2 })
	if h.u.termOK() {
		t.Fatal("Open Terminal enabled before adb attached")
	}
	h.click(&h.u.term)
	if len(calls) != 0 {
		t.Fatal("launched while not attached:", calls)
	}
	// Play the adb client: reaching the listener marks the session attached.
	c, err := net.Dial("tcp", h.u.target)
	if err != nil {
		t.Fatal(err)
	}
	defer c.Close()
	h.settle("attached", func() bool { return h.u.flow == 3 })
	if !h.u.termOK() {
		t.Fatal("Open Terminal disabled while attached")
	}
	h.frame(300 * time.Millisecond)
	shot(h, "gio_t_connected_terminal")
	h.click(&h.u.term)
	if len(calls) != 1 || calls[0] != h.u.target || h.u.msg.kind != "info" || !strings.Contains(h.u.msg.text, "Terminal opened") {
		t.Fatal(calls, h.u.msg)
	}
	fail = errNoTerm
	h.click(&h.u.term)
	if h.u.msg.kind != "err" || h.u.msg.text != errNoTerm.Error() {
		t.Fatal(h.u.msg)
	}
	shot(h, "gio_t_terminal_error")
	h.click(&h.u.connect)
	h.settle("ended", func() bool { return !h.u.busy })
	if h.u.termOK() || h.u.target != "" {
		t.Fatal("Open Terminal still enabled after disconnect")
	}
}

func TestUICarViewerOnlyWhenAttached(t *testing.T) {
	noAdb(t)
	fakeScrcpy(t)
	h := newHarness(t, fakeGate(t, "OK", ""), "tcEXAMPLEADDRESS")
	h.click(&h.u.viewBtn) // idle: the button is not even drawn
	if h.u.ctl.view.running() {
		t.Fatal("viewer started while not connected")
	}
	h.typ("123456")
	h.click(&h.u.connect)
	h.settle("gate", func() bool { return h.u.flow == 2 })
	h.click(&h.u.viewBtn) // gate open, adb not attached yet: disabled
	if h.u.ctl.view.running() {
		t.Fatal("viewer started before adb attached")
	}
	shot(h, "scrcpy_t_viewer_disabled")
	h.u.post(func(gtx layout.Context) { h.u.onEvent(gtx, "attached", adbAddr(defaultAdbPort)) })
	h.frame(16 * time.Millisecond)
	h.frame(300 * time.Millisecond)
	shot(h, "scrcpy_t_viewer_enabled")
	h.click(&h.u.viewBtn)
	if !h.u.ctl.view.running() || h.u.msg.text != "Opening the car screen in scrcpy…" {
		t.Fatal("viewer not started", h.u.msg)
	}
	h.click(&h.u.viewBtn)
	if h.u.msg.text != "Car viewer is already open." {
		t.Fatal(h.u.msg)
	}
	done := h.u.ctl.view.done
	h.click(&h.u.connect) // Disconnect
	h.settle("ended", func() bool { return !h.u.busy })
	select {
	case <-done:
	case <-time.After(5 * time.Second):
		t.Fatal("viewer survived Disconnect")
	}
}
