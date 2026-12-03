package main

import (
	"errors"
	"image"
	"strconv"
	"strings"
	"time"

	"gioui.org/font"
	"gioui.org/gesture"
	"gioui.org/io/clipboard"
	"gioui.org/io/event"
	"gioui.org/io/key"
	"gioui.org/io/pointer"
	"gioui.org/layout"
	"gioui.org/op"
	"gioui.org/op/clip"
	"gioui.org/op/paint"
	"gioui.org/text"
	"gioui.org/unit"
	"gioui.org/widget"
	"gioui.org/x/explorer"
	"gioui.org/x/styledtext"
)

type modalKind int

const (
	modalNone modalKind = iota
	modalPair
	modalRename
	modalDelete
	modalPort
)

// modalState is the open dialog. closing keeps it drawn for its 170 ms exit.
type modalState struct {
	kind    modalKind
	closing bool
	anim    anim
	scrim   int
}

func (u *ui) openModal(gtx layout.Context, k modalKind) {
	u.menu.open = false
	u.modal = modalState{kind: k}
	u.modal.anim.start(gtx.Now, 200*time.Millisecond)
}

func (u *ui) closeModal(gtx layout.Context) {
	if u.modal.kind == modalNone || u.modal.closing {
		return
	}
	u.modal.closing = true
	u.modal.anim.start(gtx.Now, 170*time.Millisecond)
	u.focus = 3
}

func (u *ui) layoutModal(gtx layout.Context) {
	m := &u.modal
	if m.kind == modalNone {
		return
	}
	p := m.anim.at(gtx, 0)
	alpha, scale := easeOut(p), lerp(.96, 1, easeOut(p))
	if m.closing {
		if p >= 1 {
			*m = modalState{}
			gtx.Execute(op.InvalidateCmd{}) // one more frame so the code boxes take focus back
			return
		}
		alpha, scale = 1-easeOut(p), lerp(1, .97, easeOut(p))
	}
	sz := gtx.Constraints.Max
	defer paint.PushOpacity(gtx.Ops, alpha).Pop()
	area := clip.Rect{Max: sz}.Push(gtx.Ops)
	paint.Fill(gtx.Ops, argb(0x73000000))
	event.Op(gtx.Ops, &m.scrim) // the scrim swallows clicks meant for the window behind
	for {
		if _, ok := gtx.Event(pointer.Filter{Target: &m.scrim, Kinds: pointer.Press}); !ok {
			break
		}
	}
	area.Pop()

	dgtx := gtx
	if m.closing {
		dgtx = gtx.Disabled()
	}
	w := gtx.Dp(400)
	if m.kind == modalPair {
		w = gtx.Dp(460)
	}
	dgtx.Constraints = layout.Constraints{Min: image.Pt(w, 0), Max: image.Pt(w, sz.Y-gtx.Dp(16))}
	rec := op.Record(gtx.Ops)
	var d layout.Dimensions
	switch m.kind {
	case modalPair:
		d = u.layoutPair(dgtx)
	case modalRename:
		d = u.layoutRename(dgtx)
	case modalDelete:
		d = u.layoutDelete(dgtx)
	case modalPort:
		d = u.layoutPort(dgtx)
	}
	call := rec.Stop()
	defer op.Offset(image.Pt((sz.X-d.Size.X)/2, (sz.Y-d.Size.Y)/2)).Push(gtx.Ops).Pop()
	defer scaleAt(gtx.Ops, d.Size, scale).Pop()
	shadow(gtx.Ops, image.Rectangle{Max: d.Size}, gtx.Dp(8), gtx.Dp(16))
	call.Add(gtx.Ops)
}

// dialog draws a Fluent dialog: title and body on the card colour, buttons on a darker footer.
func (u *ui) dialog(gtx layout.Context, title string, body layout.Widget, buttons ...layout.Widget) layout.Dimensions {
	w := gtx.Constraints.Min.X
	gtx.Constraints.Max.X = w
	rb := op.Record(gtx.Ops)
	bd := layout.Inset{Top: 20, Bottom: 20, Left: 24, Right: 24}.Layout(gtx, func(gtx layout.Context) layout.Dimensions {
		return layout.Flex{Axis: layout.Vertical}.Layout(gtx,
			layout.Rigid(func(gtx layout.Context) layout.Dimensions {
				return u.label(gtx, title, 20, fontSemi, cText)
			}),
			layout.Rigid(layout.Spacer{Height: 8}.Layout),
			layout.Rigid(body),
		)
	})
	bodyCall := rb.Stop()
	rf := op.Record(gtx.Ops)
	fd := layout.Inset{Top: 16, Bottom: 16, Left: 24, Right: 24}.Layout(gtx, func(gtx layout.Context) layout.Dimensions {
		gtx.Constraints.Min.X = gtx.Constraints.Max.X
		return layout.E.Layout(gtx, func(gtx layout.Context) layout.Dimensions {
			var kids []layout.FlexChild
			for i, b := range buttons {
				if i > 0 {
					kids = append(kids, layout.Rigid(layout.Spacer{Width: 8}.Layout))
				}
				kids = append(kids, layout.Rigid(b))
			}
			return layout.Flex{}.Layout(gtx, kids...)
		})
	})
	footCall := rf.Stop()
	sz := image.Pt(w, bd.Size.Y+fd.Size.Y)
	r := image.Rectangle{Max: sz}
	fillRRect(gtx.Ops, r, gtx.Dp(8), rgb(0x444444))
	inner := clip.UniformRRect(r.Inset(gtx.Dp(1)), gtx.Dp(7)).Push(gtx.Ops)
	paint.Fill(gtx.Ops, cCard)
	fillRect(gtx.Ops, image.Rect(0, bd.Size.Y, w, sz.Y), cBg)
	fillRect(gtx.Ops, image.Rect(0, bd.Size.Y, w, bd.Size.Y+gtx.Dp(1)), rgb(0x3a3a3a))
	inner.Pop()
	bodyCall.Add(gtx.Ops)
	o := op.Offset(image.Pt(0, bd.Size.Y)).Push(gtx.Ops)
	footCall.Add(gtx.Ops)
	o.Pop()
	return layout.Dimensions{Size: sz}
}

// modalKeys reads modal-wide keys. It matches regardless of focus, so call it before the widgets
// that must not see a key, or after the ones that should get it first.
func modalKeys(gtx layout.Context, names ...key.Name) []key.Name {
	var fs []event.Filter
	for _, n := range names {
		f := key.Filter{Name: n}
		if len(n) == 1 { // letters are shortcuts (Ctrl+V)
			f.Required = key.ModShortcut
		}
		fs = append(fs, f)
	}
	var out []key.Name
	for {
		e, ok := gtx.Event(fs...)
		if !ok {
			break
		}
		if ke, ok := e.(key.Event); ok && ke.State == key.Press {
			out = append(out, ke.Name)
		}
	}
	return out
}

// textField draws a 36 dp Fluent text box around ed. A click anywhere in the box focuses it.
func (u *ui) textField(gtx layout.Context, ed *widget.Editor, click *gesture.Click, f fontSpec, hint string, ok bool) layout.Dimensions {
	w, h := gtx.Constraints.Max.X, gtx.Dp(36)
	sz := image.Pt(w, h)
	for {
		e, more := click.Update(gtx.Source)
		if !more {
			break
		}
		if e.Kind == gesture.KindPress {
			gtx.Execute(key.FocusCmd{Tag: ed})
		}
	}
	focused := gtx.Focused(ed)
	bottom := rgb(0x6a6a6a)
	if focused || ok {
		bottom = cAccent
	}
	fieldBox(gtx.Ops, sz, gtx.Dp(4), gtx.Dp(1), gtx.Dp(2), cCell, cStroke2, bottom)
	a := clip.Rect{Max: sz}.Push(gtx.Ops)
	click.Add(gtx.Ops)
	pointer.CursorText.Add(gtx.Ops)
	a.Pop()

	pad := gtx.Dp(10)
	egtx := gtx
	egtx.Constraints = layout.Constraints{Min: image.Pt(w-2*pad, 0), Max: image.Pt(w-2*pad, h)}
	if ed.Len() == 0 && hint != "" {
		rec := op.Record(gtx.Ops)
		hd := u.label(egtx, hint, f.size, f.font, cText3)
		call := rec.Stop()
		o := op.Offset(image.Pt(pad, (h-hd.Size.Y)/2)).Push(gtx.Ops)
		call.Add(gtx.Ops)
		o.Pop()
	}
	rec := op.Record(gtx.Ops)
	tm := op.Record(gtx.Ops)
	paint.ColorOp{Color: cText}.Add(gtx.Ops)
	textMat := tm.Stop()
	sm := op.Record(gtx.Ops)
	paint.ColorOp{Color: withAlpha(cAccent, .45)}.Add(gtx.Ops)
	selMat := sm.Stop()
	ed2 := ed.Layout(egtx, u.shaper, f.font, f.size, textMat, selMat)
	call := rec.Stop()
	o := op.Offset(image.Pt(pad, (h-ed2.Size.Y)/2)).Push(gtx.Ops)
	call.Add(gtx.Ops)
	o.Pop()
	return layout.Dimensions{Size: sz}
}

type fontSpec struct {
	font font.Font
	size unit.Sp
}

// ---- car menu (gear) ----

type carMenu struct {
	open    bool
	car     carView
	anim    anim
	up      bool
	rename  widget.Clickable
	port    widget.Clickable
	del     widget.Clickable
	catcher int
	focus   int
}

func (u *ui) openMenu(gtx layout.Context, c carView, r *carRow) {
	if u.menu.open && u.menu.car.ID == c.ID {
		u.menu.open = false
		return
	}
	// Open upwards when the menu would leave the window (the press position says where the gear is).
	up := int(u.lastPtr.Y)+gtx.Dp(14+4+116) > u.winH-gtx.Dp(8)
	u.menu = carMenu{open: true, car: c, up: up, focus: 3}
	u.menu.anim.start(gtx.Now, 140*time.Millisecond)
}

// layoutMenu runs inside the gear's coordinates and defers the drawing so it lands on top.
func (u *ui) layoutMenu(gtx layout.Context, gear image.Point) {
	m := &u.menu
	if m.rename.Clicked(gtx) {
		m.open = false
		u.openRename(gtx, m.car)
		return
	}
	if m.port.Clicked(gtx) {
		m.open = false
		u.openPort(gtx)
		return
	}
	if m.del.Clicked(gtx) {
		m.open = false
		u.openDelete(gtx, m.car)
		return
	}
	rec := op.Record(gtx.Ops)
	// Clicks outside the menu close it (and do nothing else).
	a := clip.Rect(image.Rect(-8000, -8000, 8000, 8000)).Push(gtx.Ops)
	event.Op(gtx.Ops, &m.catcher)
	for {
		e, ok := gtx.Event(pointer.Filter{Target: &m.catcher, Kinds: pointer.Press})
		if !ok {
			break
		}
		if pe, ok := e.(pointer.Event); ok && pe.Kind == pointer.Press {
			m.open = false
		}
	}
	a.Pop()

	w := gtx.Dp(176)
	pgtx := gtx
	pgtx.Constraints = layout.Exact(image.Pt(w-gtx.Dp(8), gtx.Dp(32)))
	pr := op.Record(gtx.Ops)
	o := op.Offset(image.Pt(gtx.Dp(4), gtx.Dp(4))).Push(gtx.Ops)
	u.menuItem(pgtx, &m.rename, icEdit, "Rename", false)
	op.Offset(image.Pt(0, gtx.Dp(32))).Add(gtx.Ops)
	u.menuItem(pgtx, &m.port, icPort, "Local ADB port", false)
	op.Offset(image.Pt(0, gtx.Dp(32))).Add(gtx.Ops)
	fillRect(gtx.Ops, image.Rect(gtx.Dp(2), gtx.Dp(4), w-gtx.Dp(10), gtx.Dp(5)), cStroke)
	op.Offset(image.Pt(0, gtx.Dp(9))).Add(gtx.Ops)
	u.menuItem(pgtx, &m.del, icDelete, "Delete this car", true)
	o.Pop()
	items := pr.Stop()
	h := gtx.Dp(4 + 32 + 32 + 9 + 32 + 4)
	if m.focus > 0 {
		m.focus--
		if gtx.Focused(&m.rename) || gtx.Focused(&m.port) || gtx.Focused(&m.del) {
			m.focus = 0
		} else {
			gtx.Execute(key.FocusCmd{Tag: &m.rename})
			gtx.Execute(op.InvalidateCmd{})
		}
	}

	pos := image.Pt(gear.X-w, gear.Y+gtx.Dp(4))
	if m.up {
		pos.Y = -gtx.Dp(4) - h
	}
	p := easeOut(m.anim.at(gtx, 0))
	dy := (1 - p) * float32(-gtx.Dp(4))
	if m.up {
		dy = -dy
	}
	op.Offset(pos.Add(image.Pt(0, int(dy)))).Add(gtx.Ops)
	sz := image.Pt(w, h)
	originY := float32(0)
	if m.up {
		originY = float32(h)
	}
	op.Affine(scaleAround(float32(w), originY, .96+.04*p)).Add(gtx.Ops)
	fade := paint.PushOpacity(gtx.Ops, p)
	shadow(gtx.Ops, image.Rectangle{Max: sz}, gtx.Dp(6), gtx.Dp(12))
	fillRRect(gtx.Ops, image.Rectangle{Max: sz}, gtx.Dp(6), cStroke2)
	fillRRect(gtx.Ops, image.Rectangle{Max: sz}.Inset(gtx.Dp(1)), gtx.Dp(5), cCard)
	items.Add(gtx.Ops)
	fade.Pop()
	op.Defer(gtx.Ops, rec.Stop())
}

func (u *ui) menuItem(gtx layout.Context, b *widget.Clickable, ic *widget.Icon, label string, danger bool) layout.Dimensions {
	return b.Layout(gtx, func(gtx layout.Context) layout.Dimensions {
		sz := gtx.Constraints.Max
		if b.Hovered() || gtx.Focused(b) {
			fillRRect(gtx.Ops, image.Rectangle{Max: sz}, gtx.Dp(4), rgb(0x3a3a3a))
		}
		fg := cText
		if danger {
			fg = cBad
		}
		o := op.Offset(image.Pt(gtx.Dp(10), (sz.Y-gtx.Dp(16))/2)).Push(gtx.Ops)
		drawIcon(gtx, ic, 16, fg)
		o.Pop()
		lgtx := gtx
		lgtx.Constraints.Min = image.Point{}
		rec := op.Record(gtx.Ops)
		d := u.label(lgtx, label, 14, fontUI, fg)
		call := rec.Stop()
		o = op.Offset(image.Pt(gtx.Dp(36), (sz.Y-d.Size.Y)/2)).Push(gtx.Ops)
		call.Add(gtx.Ops)
		o.Pop()
		hand(gtx)
		return layout.Dimensions{Size: sz}
	})
}

// ---- Pair dialog ----

type pairDialog struct {
	addr     widget.Editor
	box      gesture.Click
	last     string // last address text seen, to tell real edits from SetText
	id       string // Device ID of the pending address, "" = none
	idAnim   anim
	note     note
	reading  bool
	scanT    time.Time
	fromQR   bool
	tok      int
	focus    int
	ok       widget.Clickable
	cancel   widget.Clickable
	browse   widget.Clickable
	browsing bool
}

func (p *pairDialog) init() {
	p.addr.SingleLine = true
	p.addr.Submit = true
	p.addr.Mask = '•'
}

func (p *pairDialog) setID(gtx layout.Context, id string) {
	if id != p.id {
		p.id = id
		if id != "" {
			p.idAnim.start(gtx.Now, 220*time.Millisecond)
		}
	}
}

func (u *ui) openPair(gtx layout.Context) {
	if u.modal.kind != modalNone && !u.modal.closing {
		return
	}
	p := &u.pair
	p.tok++
	p.addr.SetText("")
	p.last, p.id, p.note, p.reading, p.fromQR = "", "", note{}, false, false
	p.focus = 5
	u.ctl.clearPending()
	u.openModal(gtx, modalPair)
}

func (u *ui) closePair(gtx layout.Context) {
	p := &u.pair
	p.tok++ // drop late QR results
	u.ctl.clearPending()
	p.addr.SetText("")
	p.last = ""
	u.closeModal(gtx)
}

// pairTyped follows the address field. Invalid text just leaves the ID slots empty.
func (u *ui) pairTyped(gtx layout.Context) {
	p := &u.pair
	t := strings.TrimSpace(p.addr.Text())
	if t == p.last {
		return
	}
	p.last = t
	p.tok++
	p.fromQR, p.reading = false, false
	p.note = note{}
	if t == "" {
		u.ctl.clearPending()
		p.setID(gtx, "")
		return
	}
	id, err := u.ctl.setPending(t)
	if err != nil {
		id = ""
	}
	p.setID(gtx, id)
}

// scan decodes a picture in the background; only the newest request may change the dialog.
func (u *ui) scan(gtx layout.Context, load func() (image.Image, error)) {
	p := &u.pair
	p.tok++
	tok := p.tok
	p.reading, p.scanT, p.fromQR = true, gtx.Now, false
	p.note = note{"info", "Reading QR…"}
	go func() {
		img, err := load()
		addr := ""
		if err == nil {
			addr, err = qrAddress(img)
		}
		u.post(func(gtx layout.Context) {
			if tok != p.tok || u.modal.kind != modalPair || u.modal.closing {
				return
			}
			p.reading = false
			id := ""
			if err == nil {
				id, err = u.ctl.setPending(addr)
			}
			if err != nil {
				u.ctl.clearPending()
				p.setID(gtx, "")
				p.note = note{"err", err.Error()}
				return
			}
			p.addr.SetText("")
			p.last = ""
			p.fromQR = true
			p.setID(gtx, id)
			p.note = note{"info", "Check the Device ID, then press Pair."}
		})
	}()
}

// pastePair handles Ctrl+V in the Pair dialog: a clipboard picture is read as a QR screenshot,
// anything else is pasted into the address field as text.
func (u *ui) pastePair(gtx layout.Context) {
	p := &u.pair
	p.tok++
	tok := p.tok
	go func() {
		img, err := u.nat.clipImage()
		u.post(func(gtx layout.Context) {
			if tok != p.tok || u.modal.kind != modalPair || u.modal.closing {
				return
			}
			if img == nil && err == nil {
				gtx.Execute(key.FocusCmd{Tag: &p.addr})
				gtx.Execute(clipboard.ReadCmd{Tag: &p.addr})
				return
			}
			u.scan(gtx, func() (image.Image, error) { return img, err })
		})
	}()
}

func (u *ui) chooseFile() {
	p := &u.pair
	if p.browsing {
		return
	}
	p.browsing = true
	go func() {
		rc, err := u.exp.ChooseFile(".png", ".jpg", ".jpeg", ".gif", ".bmp", ".webp")
		var img image.Image
		if err == nil {
			img, err = readImage(rc)
			rc.Close()
		}
		u.post(func(gtx layout.Context) {
			p.browsing = false
			if errors.Is(err, explorer.ErrUserDecline) || u.modal.kind != modalPair || u.modal.closing {
				return
			}
			u.scan(gtx, func() (image.Image, error) { return img, err })
		})
	}()
}

func (u *ui) doPair(gtx layout.Context) {
	p := &u.pair
	if p.id == "" || p.reading {
		return
	}
	id, dup, err := u.ctl.pairSave()
	if err != nil {
		p.note = note{"err", err.Error()}
		return
	}
	u.closePair(gtx)
	u.refresh()
	if !u.busy && u.sel != id {
		u.sel = id
		u.code.reset()
		u.bad = -1
		u.hdr.start(gtx.Now, 220*time.Millisecond)
	}
	if dup {
		u.say("info", "Already paired: "+id)
		return
	}
	if r := u.rows[id]; r != nil {
		r.enter.start(gtx.Now, 260*time.Millisecond)
	}
	u.say("info", "Paired "+id)
}

func (u *ui) layoutPair(gtx layout.Context) layout.Dimensions {
	p := &u.pair
	// Modal keys first, so Ctrl+V reaches us before the focused address field.
	for _, k := range modalKeys(gtx, key.NameEscape, "V", "C", "X") {
		switch k {
		case key.NameEscape:
			u.closePair(gtx)
		case "V":
			u.pastePair(gtx)
		}
		// Ctrl+C and Ctrl+X are swallowed: the masked address must not be copied out.
	}
	if p.cancel.Clicked(gtx) {
		u.closePair(gtx)
	}
	if p.ok.Clicked(gtx) {
		u.doPair(gtx)
	}
	if p.browse.Clicked(gtx) {
		u.chooseFile()
	}
	for {
		ev, ok := p.addr.Update(gtx)
		if !ok {
			break
		}
		switch ev.(type) {
		case widget.ChangeEvent:
			u.pairTyped(gtx)
		case widget.SubmitEvent:
			u.doPair(gtx)
		}
	}
	if p.focus > 0 {
		p.focus--
		if gtx.Focused(&p.addr) {
			p.focus = 0
		} else {
			gtx.Execute(key.FocusCmd{Tag: &p.addr})
			gtx.Execute(op.InvalidateCmd{})
		}
	}
	para := "On the car: Dev Tool → Remote → Pair PC (needs PIN). Then drop the QR screenshot here, or paste the address."
	if !u.dropOK {
		para = "On the car: Dev Tool → Remote → Pair PC (needs PIN). Then paste the QR screenshot (Ctrl+V), choose the file, or paste the address."
	}
	body := func(gtx layout.Context) layout.Dimensions {
		return layout.Flex{Axis: layout.Vertical}.Layout(gtx,
			layout.Rigid(func(gtx layout.Context) layout.Dimensions {
				return u.labelOpt(gtx, para, 14, fontUI, cText2, 0, text.Start)
			}),
			layout.Rigid(layout.Spacer{Height: 12}.Layout),
			layout.Rigid(u.dropZone),
			layout.Rigid(func(gtx layout.Context) layout.Dimensions {
				return layout.Inset{Top: 10, Bottom: 8}.Layout(gtx, func(gtx layout.Context) layout.Dimensions {
					return u.divider(gtx, "or paste the address")
				})
			}),
			layout.Rigid(func(gtx layout.Context) layout.Dimensions {
				return u.textField(gtx, &p.addr, &p.box, fontSpec{fontUI, 13}, "tc…", p.id != "" && !p.fromQR)
			}),
			layout.Rigid(func(gtx layout.Context) layout.Dimensions {
				return layout.Inset{Top: 12, Bottom: 6}.Layout(gtx, func(gtx layout.Context) layout.Dimensions {
					return u.label(gtx, "Device ID", 13, fontSemi, cText)
				})
			}),
			layout.Rigid(func(gtx layout.Context) layout.Dimensions {
				return u.idCells(gtx, p.id, idBig, false, p.idAnim)
			}),
			layout.Rigid(func(gtx layout.Context) layout.Dimensions {
				if p.note.kind == "" {
					return layout.Dimensions{}
				}
				return layout.Inset{Top: 10}.Layout(gtx, func(gtx layout.Context) layout.Dimensions {
					return u.noteBox(gtx, p.note)
				})
			}),
		)
	}
	d := u.dialog(gtx, "Pair a car", body,
		func(gtx layout.Context) layout.Dimensions {
			return u.button(gtx, &p.ok, "Pair", btnAccent, p.id != "" && !p.reading, 96, nil)
		},
		func(gtx layout.Context) layout.Dimensions {
			return u.button(gtx, &p.cancel, "Cancel", btnPlain, true, 96, nil)
		},
	)
	// Enter anywhere else in the dialog pairs once an address is ready (focused buttons got it first).
	for _, k := range modalKeys(gtx, key.NameReturn, key.NameEnter) {
		_ = k
		u.doPair(gtx)
	}
	return d
}

func (u *ui) divider(gtx layout.Context, s string) layout.Dimensions {
	rec := op.Record(gtx.Ops)
	lgtx := gtx
	lgtx.Constraints.Min = image.Point{}
	ld := u.label(lgtx, s, 12, fontUI, cText3)
	call := rec.Stop()
	w := gtx.Constraints.Max.X
	lx := (w - ld.Size.X) / 2
	y := ld.Size.Y / 2
	fillRect(gtx.Ops, image.Rect(0, y, lx-gtx.Dp(8), y+gtx.Dp(1)), rgb(0x3a3a3a))
	fillRect(gtx.Ops, image.Rect(lx+ld.Size.X+gtx.Dp(8), y, w, y+gtx.Dp(1)), rgb(0x3a3a3a))
	o := op.Offset(image.Pt(lx, 0)).Push(gtx.Ops)
	call.Add(gtx.Ops)
	o.Pop()
	return layout.Dimensions{Size: image.Pt(w, ld.Size.Y)}
}

func (u *ui) dropZone(gtx layout.Context) layout.Dimensions {
	p := &u.pair
	w, h := gtx.Constraints.Max.X, gtx.Dp(84)
	sz := image.Pt(w, h)
	fillRRect(gtx.Ops, image.Rectangle{Max: sz}, gtx.Dp(6), rgb(0x222222))
	dashedBorder(gtx.Ops, sz, gtx.Dp(6), max(1, gtx.Dp(1.5)), gtx.Dp(6), gtx.Dp(4), cStroke2)
	if p.reading {
		t := float32(gtx.Now.Sub(p.scanT)%(900*time.Millisecond)) / float32(900*time.Millisecond)
		y := int(t * float32(h-gtx.Dp(2)))
		st := clip.UniformRRect(image.Rectangle{Max: sz}, gtx.Dp(6)).Push(gtx.Ops)
		fillRect(gtx.Ops, image.Rect(0, y-gtx.Dp(6), w, y), withAlpha(cAccent, .15))
		fillRect(gtx.Ops, image.Rect(0, y, w, y+gtx.Dp(2)), cAccent)
		st.Pop()
		gtx.Execute(op.InvalidateCmd{})
	}
	title := "Drop a screenshot of the QR here"
	sub := "or press Ctrl+V · "
	if !u.dropOK {
		title, sub = "Paste a screenshot of the QR here", "press Ctrl+V · "
	}
	ic, icc := icDown, cText3
	switch {
	case p.reading:
		title = "Reading QR…"
	case p.fromQR:
		title, ic, icc = "Address read from QR", icChecked, cAccent
	}
	gtx.Constraints = layout.Exact(sz)
	layout.Center.Layout(gtx, func(gtx layout.Context) layout.Dimensions {
		gtx.Constraints.Min = image.Point{}
		return layout.Flex{Axis: layout.Vertical, Alignment: layout.Middle}.Layout(gtx,
			layout.Rigid(func(gtx layout.Context) layout.Dimensions { return drawIcon(gtx, ic, 20, icc) }),
			layout.Rigid(layout.Spacer{Height: 2}.Layout),
			layout.Rigid(func(gtx layout.Context) layout.Dimensions {
				return u.label(gtx, title, 13, fontSemi, cText)
			}),
			layout.Rigid(func(gtx layout.Context) layout.Dimensions {
				return layout.Flex{}.Layout(gtx,
					layout.Rigid(func(gtx layout.Context) layout.Dimensions {
						return u.label(gtx, sub, 12, fontUI, cText3)
					}),
					layout.Rigid(func(gtx layout.Context) layout.Dimensions {
						return p.browse.Layout(gtx, func(gtx layout.Context) layout.Dimensions {
							c := cAccent
							if p.browse.Hovered() {
								c = rgb(0xffb07a)
							}
							d := u.label(gtx, "choose a file", 12, fontUI, c)
							if p.browse.Hovered() || gtx.Focused(&p.browse) {
								fillRect(gtx.Ops, image.Rect(0, d.Size.Y-gtx.Dp(2), d.Size.X, d.Size.Y-gtx.Dp(1)), c)
							}
							hand(gtx)
							return d
						})
					}),
				)
			}),
		)
	})
	return layout.Dimensions{Size: sz}
}

// ---- Rename dialog ----

type renameDialog struct {
	car    carView
	ed     widget.Editor
	box    gesture.Click
	note   note
	focus  int
	save   widget.Clickable
	cancel widget.Clickable
}

func (u *ui) openRename(gtx layout.Context, c carView) {
	r := &u.ren
	r.car = c
	r.ed.SetText(c.Name)
	r.ed.SetCaret(len([]rune(c.Name)), 0) // select all, caret at the end
	r.note = note{}
	r.focus = 5
	u.openModal(gtx, modalRename)
}

func (u *ui) doRename(gtx layout.Context) {
	r := &u.ren
	name := strings.TrimSpace(r.ed.Text())
	if name == "" {
		return
	}
	if err := u.ctl.rename(r.car.ID, name); err != nil {
		r.note = note{"err", err.Error()}
		return
	}
	u.closeModal(gtx)
	u.refresh()
	u.say("info", "Renamed to "+name)
}

func (u *ui) layoutRename(gtx layout.Context) layout.Dimensions {
	r := &u.ren
	for range modalKeys(gtx, key.NameEscape) {
		u.closeModal(gtx)
	}
	if r.cancel.Clicked(gtx) {
		u.closeModal(gtx)
	}
	if r.save.Clicked(gtx) {
		u.doRename(gtx)
	}
	for {
		ev, ok := r.ed.Update(gtx)
		if !ok {
			break
		}
		if _, ok := ev.(widget.SubmitEvent); ok {
			u.doRename(gtx)
		}
	}
	if r.focus > 0 {
		r.focus--
		if gtx.Focused(&r.ed) {
			r.focus = 0
		} else {
			gtx.Execute(key.FocusCmd{Tag: &r.ed})
			gtx.Execute(op.InvalidateCmd{})
		}
	}
	can := strings.TrimSpace(r.ed.Text()) != ""
	body := func(gtx layout.Context) layout.Dimensions {
		return layout.Flex{Axis: layout.Vertical}.Layout(gtx,
			layout.Rigid(func(gtx layout.Context) layout.Dimensions {
				return layout.Inset{Bottom: 6}.Layout(gtx, func(gtx layout.Context) layout.Dimensions {
					return u.label(gtx, "Name", 13, fontSemi, cText)
				})
			}),
			layout.Rigid(func(gtx layout.Context) layout.Dimensions {
				return u.textField(gtx, &r.ed, &r.box, fontSpec{fontUI, 14}, "", false)
			}),
			layout.Rigid(func(gtx layout.Context) layout.Dimensions {
				if r.note.kind == "" {
					return layout.Dimensions{}
				}
				return layout.Inset{Top: 10}.Layout(gtx, func(gtx layout.Context) layout.Dimensions {
					return u.noteBox(gtx, r.note)
				})
			}),
		)
	}
	return u.dialog(gtx, "Rename car", body,
		func(gtx layout.Context) layout.Dimensions {
			return u.button(gtx, &r.save, "Save", btnAccent, can, 96, nil)
		},
		func(gtx layout.Context) layout.Dimensions {
			return u.button(gtx, &r.cancel, "Cancel", btnPlain, true, 96, nil)
		},
	)
}

// ---- Delete confirmation ----

type deleteDialog struct {
	car    carView
	note   note
	focus  int
	del    widget.Clickable
	cancel widget.Clickable
}

func (u *ui) openDelete(gtx layout.Context, c carView) {
	d := &u.del
	d.car, d.note, d.focus = c, note{}, 5
	u.openModal(gtx, modalDelete)
}

func (u *ui) layoutDelete(gtx layout.Context) layout.Dimensions {
	d := &u.del
	// Enter and Escape both mean Cancel here and are read before the buttons, so no key deletes.
	if len(modalKeys(gtx, key.NameEscape, key.NameReturn, key.NameEnter)) > 0 {
		u.closeModal(gtx)
	}
	if d.cancel.Clicked(gtx) {
		u.closeModal(gtx)
	}
	if d.del.Clicked(gtx) {
		if err := u.ctl.remove(d.car.ID); err != nil {
			d.note = note{"err", err.Error()}
		} else {
			u.closeModal(gtx)
			u.refresh()
			u.code.reset()
			u.say("info", "Deleted "+d.car.Name)
		}
	}
	if d.focus > 0 {
		d.focus--
		if gtx.Focused(&d.cancel) {
			d.focus = 0
		} else {
			gtx.Execute(key.FocusCmd{Tag: &d.cancel})
			gtx.Execute(op.InvalidateCmd{})
		}
	}
	body := func(gtx layout.Context) layout.Dimensions {
		return layout.Flex{Axis: layout.Vertical}.Layout(gtx,
			layout.Rigid(func(gtx layout.Context) layout.Dimensions {
				st := styledtext.Text(u.shaper,
					styledtext.SpanStyle{Font: fontUI, Size: 14, Color: cText2, Content: "Delete "},
					styledtext.SpanStyle{Font: fontSemi, Size: 14, Color: cText, Content: d.car.Name + " (" + d.car.ID + ")"},
					styledtext.SpanStyle{Font: fontUI, Size: 14, Color: cText2, Content: " from this PC?"},
				)
				st.LineHeight = 20
				return st.Layout(gtx, nil)
			}),
			layout.Rigid(layout.Spacer{Height: 10}.Layout),
			layout.Rigid(func(gtx layout.Context) layout.Dimensions {
				return u.labelOpt(gtx, "Its saved address is removed from this computer. The car itself is not changed. You can pair it again later with the QR code.", 14, fontUI, cText2, 0, text.Start)
			}),
			layout.Rigid(func(gtx layout.Context) layout.Dimensions {
				if d.note.kind == "" {
					return layout.Dimensions{}
				}
				return layout.Inset{Top: 10}.Layout(gtx, func(gtx layout.Context) layout.Dimensions {
					return u.noteBox(gtx, d.note)
				})
			}),
		)
	}
	return u.dialog(gtx, "Delete this car?", body,
		func(gtx layout.Context) layout.Dimensions {
			return u.button(gtx, &d.del, "Delete", btnDangerFill, true, 96, nil)
		},
		func(gtx layout.Context) layout.Dimensions {
			return u.button(gtx, &d.cancel, "Cancel", btnPlain, true, 96, nil)
		},
	)
}

// ---- Local ADB port (app-wide; opened from any car's menu) ----

type portDialog struct {
	ed     widget.Editor
	box    gesture.Click
	note   note
	focus  int
	save   widget.Clickable
	cancel widget.Clickable
}

func (u *ui) openPort(gtx layout.Context) {
	p := &u.port
	t := strconv.Itoa(u.ctl.adbPort())
	p.ed.SetText(t)
	p.ed.SetCaret(len(t), 0)
	p.note, p.focus = note{}, 5
	u.openModal(gtx, modalPort)
}

func (u *ui) doPort(gtx layout.Context) {
	p := &u.port
	port, err := u.ctl.setAdbPort(p.ed.Text())
	if err != nil {
		p.note = note{"err", err.Error()}
		return
	}
	u.closeModal(gtx)
	u.say("info", "Local ADB port set to "+strconv.Itoa(port)+".")
}

func (u *ui) layoutPort(gtx layout.Context) layout.Dimensions {
	p := &u.port
	for range modalKeys(gtx, key.NameEscape) {
		u.closeModal(gtx)
	}
	if p.cancel.Clicked(gtx) {
		u.closeModal(gtx)
	}
	if p.save.Clicked(gtx) {
		u.doPort(gtx)
	}
	for {
		ev, ok := p.ed.Update(gtx)
		if !ok {
			break
		}
		switch ev.(type) {
		case widget.ChangeEvent:
			p.note = note{}
		case widget.SubmitEvent:
			u.doPort(gtx)
		}
	}
	if p.focus > 0 {
		p.focus--
		if gtx.Focused(&p.ed) {
			p.focus = 0
		} else {
			gtx.Execute(key.FocusCmd{Tag: &p.ed})
			gtx.Execute(op.InvalidateCmd{})
		}
	}
	body := func(gtx layout.Context) layout.Dimensions {
		return layout.Flex{Axis: layout.Vertical}.Layout(gtx,
			layout.Rigid(func(gtx layout.Context) layout.Dimensions {
				return u.labelOpt(gtx, "adb on this PC reaches the car through 127.0.0.1 on this port. It applies to every car. Default 17555.", 14, fontUI, cText2, 0, text.Start)
			}),
			layout.Rigid(layout.Spacer{Height: 12}.Layout),
			layout.Rigid(func(gtx layout.Context) layout.Dimensions {
				return layout.Inset{Bottom: 6}.Layout(gtx, func(gtx layout.Context) layout.Dimensions {
					return u.label(gtx, "Port (1024 to 65535)", 13, fontSemi, cText)
				})
			}),
			layout.Rigid(func(gtx layout.Context) layout.Dimensions {
				gtx.Constraints.Max.X = gtx.Dp(140)
				return u.textField(gtx, &p.ed, &p.box, fontSpec{fontMono, 14}, "17555", false)
			}),
			layout.Rigid(func(gtx layout.Context) layout.Dimensions {
				if p.note.kind == "" {
					return layout.Dimensions{}
				}
				return layout.Inset{Top: 10}.Layout(gtx, func(gtx layout.Context) layout.Dimensions {
					return u.noteBox(gtx, p.note)
				})
			}),
		)
	}
	return u.dialog(gtx, "Local ADB port", body,
		func(gtx layout.Context) layout.Dimensions {
			return u.button(gtx, &p.save, "Save", btnAccent, p.ed.Len() > 0, 96, nil)
		},
		func(gtx layout.Context) layout.Dimensions {
			return u.button(gtx, &p.cancel, "Cancel", btnPlain, true, 96, nil)
		},
	)
}
