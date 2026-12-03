package main

import (
	"fmt"
	"image"
	"io"
	"os"
	"strings"
	"sync"
	"time"

	"gioui.org/app"
	"gioui.org/f32"
	"gioui.org/io/clipboard"
	"gioui.org/io/event"
	"gioui.org/io/key"
	"gioui.org/io/pointer"
	"gioui.org/io/system"
	"gioui.org/layout"
	"gioui.org/op"
	"gioui.org/op/clip"
	"gioui.org/op/paint"
	"gioui.org/text"
	"gioui.org/unit"
	"gioui.org/widget"
	"gioui.org/x/explorer"
)

const idleSub = "Enter the 6-digit code shown on the car’s Remote page."

// note is the message box under the code (kind "err" or "info"; empty = hidden).
type note struct{ kind, text string }

// ui is the Gio window. All fields belong to the window goroutine; other goroutines hand work over
// with post, which wakes the window through Invalidate.
type ui struct {
	win    *app.Window // nil in tests
	wake   func()
	ctl    *controller
	nat    native
	exp    *explorer.Explorer
	shaper *text.Shaper

	mu    sync.Mutex
	queue []func(gtx layout.Context)

	cars     []carView
	sel      string // selected car ID
	rows     map[string]*carRow
	list     layout.List
	busy     bool
	flow     int // highest lit node of the path, -1 = none
	bad      int // node drawn red after the car refused, -1 = none
	sub      string
	msg      note
	hdr      anim // header ID boxes stagger in on a new selection
	dropOK   bool // drops reach the window on this OS
	viewSeen bool
	root     int // tag of the window-wide pointer tracker
	lastPtr  f32.Point
	winH     int
	focus    int // frames left to retry focusing the code boxes

	code     codeEntry
	connect  widget.Clickable
	term     widget.Clickable // Open Terminal
	target   string           // adb address of the open session
	copyBtn  widget.Clickable // copies the adb command
	copied   anim             // "Copied" shows while this runs
	cmdIn    anim             // the command line fades in when adb attaches
	cmdDrawn string           // the command drawn in the last frame, "" = hidden
	viewBtn  widget.Clickable
	pairBtn  widget.Clickable
	pairBtn2 widget.Clickable

	menu  carMenu
	modal modalState
	pair  pairDialog
	ren   renameDialog
	del   deleteDialog
	port  portDialog
}

type carRow struct {
	click widget.Clickable
	gear  widget.Clickable
	enter anim
}

// runGUI opens the window. On macOS app.Main must own the main goroutine, so the event loop runs
// in its own goroutine and ends the process when the window closes.
func runGUI() int {
	ctl, err := newController()
	if err != nil {
		fmt.Fprintln(os.Stderr, "Error:", err)
		return 1
	}
	w := new(app.Window)
	w.Option(app.Title("EX5 Remote"), app.Size(unit.Dp(820), unit.Dp(540)), app.MinSize(unit.Dp(720), unit.Dp(500)))
	u := newUI(ctl, newNative(), w.Invalidate)
	u.win, u.exp = w, explorer.NewExplorer(w)
	go func() {
		u.loop()
		ctl.disconnect()
		ctl.view.stop()
		os.Exit(0)
	}()
	app.Main()
	return 0
}

// newUI builds the window state. wake must make the window run a frame soon (Window.Invalidate);
// tests drive frames themselves.
func newUI(ctl *controller, nat native, wake func()) *ui {
	u := &ui{ctl: ctl, nat: nat, wake: wake, shaper: newShaper(),
		rows: map[string]*carRow{}, flow: -1, bad: -1, sub: idleSub, dropOK: true, focus: 5}
	u.list.Axis = layout.Vertical
	u.pair.init()
	u.ren.ed.SingleLine, u.ren.ed.Submit, u.ren.ed.MaxLen = true, true, maxNameLen
	u.port.ed.SingleLine, u.port.ed.Submit, u.port.ed.MaxLen, u.port.ed.Filter = true, true, 5, "0123456789"
	u.refresh()
	return u
}

func (u *ui) loop() {
	var ops op.Ops
	for {
		switch e := u.win.Event().(type) {
		case app.DestroyEvent:
			return
		case app.ViewEvent:
			u.exp.ListenEvents(e)
			if err := u.nat.attach(u.win, e, u.onDrop); err != nil {
				u.dropOK = false
			}
			if !u.viewSeen {
				u.viewSeen = true
				u.win.Perform(system.ActionCenter)
			}
		case app.FrameEvent:
			u.exp.ListenEvents(e)
			gtx := app.NewContext(&ops, e)
			u.drain(gtx)
			u.frame(gtx)
			e.Frame(gtx.Ops)
		}
	}
}

// post runs f on the window goroutine before the next frame. Safe from any goroutine.
func (u *ui) post(f func(gtx layout.Context)) {
	u.mu.Lock()
	u.queue = append(u.queue, f)
	u.mu.Unlock()
	u.wake()
}

func (u *ui) drain(gtx layout.Context) {
	u.mu.Lock()
	q := u.queue
	u.queue = nil
	u.mu.Unlock()
	for _, f := range q {
		f(gtx)
	}
}

// onDrop runs on any goroutine (the Windows window procedure starts it in its own goroutine).
func (u *ui) onDrop(paths []string) {
	u.post(func(gtx layout.Context) {
		if u.modal.kind != modalNone && u.modal.kind != modalPair {
			return // a rename or delete question is open
		}
		if u.modal.kind == modalNone || u.modal.closing {
			u.openPair(gtx)
		}
		u.scan(gtx, func() (image.Image, error) { return firstImage(paths) })
	})
}

// refresh reloads the car list and keeps the selection when the car still exists.
func (u *ui) refresh() {
	cars, err := u.ctl.cars()
	if err != nil {
		u.say("err", err.Error())
		return
	}
	u.cars = cars
	found := false
	for _, c := range cars {
		if c.ID == u.sel {
			found = true
		}
		if u.rows[c.ID] == nil {
			u.rows[c.ID] = &carRow{}
		}
	}
	if !found {
		u.sel = ""
		if len(cars) > 0 {
			u.sel = cars[0].ID
		}
	}
}

func (u *ui) selected() (carView, bool) {
	for _, c := range u.cars {
		if c.ID == u.sel {
			return c, true
		}
	}
	return carView{}, false
}

func (u *ui) say(kind, text string) { u.msg = note{kind, text} }

func (u *ui) frame(gtx layout.Context) {
	u.winH = gtx.Constraints.Max.Y
	paint.Fill(gtx.Ops, cBg)
	// A window-wide pointer tracker: parents see the events of their children, so this learns
	// where every press happens (used to place the car menu).
	root := clip.Rect{Max: gtx.Constraints.Max}.Push(gtx.Ops)
	event.Op(gtx.Ops, &u.root)
	for {
		e, ok := gtx.Event(pointer.Filter{Target: &u.root, Kinds: pointer.Press | pointer.Move})
		if !ok {
			break
		}
		if pe, ok := e.(pointer.Event); ok {
			u.lastPtr = pe.Position
		}
	}
	base := gtx
	if u.modal.kind != modalNone {
		base = gtx.Disabled()
	}
	layout.UniformInset(12).Layout(base, func(gtx layout.Context) layout.Dimensions {
		return layout.Flex{}.Layout(gtx,
			layout.Rigid(u.layoutRail),
			layout.Rigid(layout.Spacer{Width: 12}.Layout),
			layout.Flexed(1, u.layoutCard),
		)
	})
	u.layoutModal(gtx)
	u.globalKeys(gtx)
	root.Pop()
}

// globalKeys handles Escape for the menu. Modal keys are handled by each modal.
func (u *ui) globalKeys(gtx layout.Context) {
	if !u.menu.open {
		return
	}
	for {
		e, ok := gtx.Event(key.Filter{Name: key.NameEscape})
		if !ok {
			break
		}
		if ke, ok := e.(key.Event); ok && ke.State == key.Press {
			u.menu.open = false
		}
	}
}

// ---- connection events ----

func (u *ui) doConnect(gtx layout.Context) {
	if u.busy {
		u.sub = "Disconnecting…"
		u.ctl.disconnect()
		return
	}
	code := u.code.value()
	if len(code) != 6 || u.sel == "" {
		return
	}
	u.msg = note{}
	u.busy, u.flow, u.bad = true, 0, -1
	u.sub = "Reaching the car…"
	err := u.ctl.connect(u.sel, code, func(state, msg string) {
		u.post(func(gtx layout.Context) { u.onEvent(gtx, state, msg) })
	})
	if err != nil {
		u.fail(gtx, err.Error())
	}
}

// openViewer launches scrcpy for the selected car; only while adb is attached.
func (u *ui) openViewer() {
	car, ok := u.selected()
	if !ok || !u.busy || u.flow < 3 {
		return
	}
	started, err := u.ctl.openViewer(car.Name, func(msg string) {
		u.post(func(gtx layout.Context) { u.say("err", msg) })
	})
	switch {
	case err != nil:
		u.say("err", err.Error())
	case !started:
		u.say("info", "Car viewer is already open.")
	default:
		u.say("info", "Opening the car screen in scrcpy…")
	}
}

func (u *ui) onEvent(gtx layout.Context, state, msg string) {
	switch state {
	case "gate":
		if !u.busy {
			return
		}
		u.flow, u.target = 2, msg
		u.sub = "Code accepted. Waiting for adb…"
		u.say("info", "Tunnel and code gate are open. Starting adb on "+msg+" …")
	case "adb":
		if u.busy && msg != "" {
			u.say("info", msg)
		}
	case "attached":
		u.flow, u.target = 3, msg
		u.cmdIn.start(gtx.Now, 220*time.Millisecond)
		u.sub = "Connected. Use adb, scrcpy or Android Studio on " + msg + "."
		u.say("info", "adb is attached to the car on "+msg+".")
	case "error":
		u.fail(gtx, msg)
	case "ended":
		u.busy, u.flow, u.target = false, -1, ""
		u.code.reset()
		u.sub = idleSub
		if msg != "" {
			u.say("err", msg)
		} else {
			u.say("info", "Session ended.")
		}
		u.focus = 3
	}
}

// termOK: Open Terminal works once adb is attached (the Car ADB node is lit).
func (u *ui) termOK() bool { return u.busy && u.flow >= 3 && u.target != "" }

// copyCmd puts the adb command of the session on the clipboard and shows "Copied" for 1.5 s.
func (u *ui) copyCmd(gtx layout.Context) {
	if !u.termOK() {
		return
	}
	gtx.Execute(clipboard.WriteCmd{Type: "application/text", Data: io.NopCloser(strings.NewReader(adbShellCmd(u.target)))})
	u.copied.start(gtx.Now, 1500*time.Millisecond)
}

// launchTerm opens the terminal; tests replace it.
var launchTerm = openTerminal

func (u *ui) doTerm() {
	if !u.termOK() {
		return
	}
	if err := launchTerm(u.target); err != nil {
		u.say("err", err.Error())
		return
	}
	u.say("info", "Terminal opened with adb shell on "+u.target+". If the shell closes at once, Shell may be off in the car's session permissions.")
}

// fail shows a refused or broken connect: red flash and shake on the code, then the boxes clear.
func (u *ui) fail(gtx layout.Context, msg string) {
	u.busy, u.flow, u.target = false, -1, ""
	u.sub = idleSub
	text := msg
	switch msg {
	case replyMsg["NO"]:
		u.bad = 2
		text = "Wrong code. Read the new code on the car and try again. 5 wrong codes lock Remote for 10 minutes."
	case replyMsg["LOCKED"], replyMsg["OFF"]:
		u.bad = 2
	}
	u.say("err", text)
	u.code.reject(gtx.Now)
	u.focus = 3
}

// pick selects a car from the rail; refused while a session is open.
func (u *ui) pick(gtx layout.Context, id string) {
	if id == u.sel {
		return
	}
	if u.busy {
		u.say("err", "Disconnect before switching car")
		return
	}
	u.sel = id
	u.code.reset()
	u.msg = note{}
	u.bad = -1
	u.hdr.start(gtx.Now, 220*time.Millisecond)
	u.focus = 3
}
