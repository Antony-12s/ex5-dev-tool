package main

import (
	"image"
	"io"
	"strings"
	"time"

	"gioui.org/gesture"
	"gioui.org/io/clipboard"
	"gioui.org/io/event"
	"gioui.org/io/key"
	"gioui.org/io/transfer"
	"gioui.org/layout"
	"gioui.org/op"
	"gioui.org/op/clip"
	"gioui.org/text"
	"gioui.org/widget"
)

// ---- left rail ----

func (u *ui) layoutRail(gtx layout.Context) layout.Dimensions {
	gtx.Constraints = layout.Exact(image.Pt(gtx.Dp(220), gtx.Constraints.Max.Y))
	return layout.Flex{Axis: layout.Vertical}.Layout(gtx,
		layout.Rigid(func(gtx layout.Context) layout.Dimensions {
			return layout.Inset{Top: 4, Left: 4, Right: 4, Bottom: 8}.Layout(gtx, func(gtx layout.Context) layout.Dimensions {
				return u.label(gtx, "Paired cars", 12, fontSemi, cText3)
			})
		}),
		layout.Flexed(1, func(gtx layout.Context) layout.Dimensions {
			return u.list.Layout(gtx, len(u.cars), func(gtx layout.Context, i int) layout.Dimensions {
				return layout.Inset{Bottom: 4}.Layout(gtx, func(gtx layout.Context) layout.Dimensions {
					return u.layoutRow(gtx, u.cars[i])
				})
			})
		}),
		layout.Rigid(layout.Spacer{Height: 6}.Layout),
		layout.Rigid(func(gtx layout.Context) layout.Dimensions {
			if u.pairBtn.Clicked(gtx) {
				u.openPair(gtx)
			}
			gtx.Constraints.Min.X = gtx.Constraints.Max.X
			return u.button(gtx, &u.pairBtn, "Pair a car", btnPlain, true, 0, icAdd)
		}),
	)
}

func (u *ui) layoutRow(gtx layout.Context, c carView) layout.Dimensions {
	r := u.rows[c.ID]
	if r == nil {
		r = &carRow{}
		u.rows[c.ID] = r
	}
	if r.click.Clicked(gtx) {
		u.pick(gtx, c.ID)
	}
	if r.gear.Clicked(gtx) {
		u.openMenu(gtx, c, r)
	}
	sel := c.ID == u.sel
	menuOpen := u.menu.open && u.menu.car.ID == c.ID
	w := gtx.Constraints.Max.X
	h := gtx.Dp(60)
	sz := image.Pt(w, h)

	// New rows slide in from the left.
	p := easeOut(r.enter.at(gtx, 0))
	defer op.Offset(image.Pt(int((1-p)*float32(-gtx.Dp(14))), 0)).Push(gtx.Ops).Pop()
	defer paintOpacity(gtx, p).Pop()

	// The row's click area is a sibling under the content, so the gear's clicks stay its own.
	cgtx := gtx
	cgtx.Constraints = layout.Exact(sz)
	r.click.Layout(cgtx, func(gtx layout.Context) layout.Dimensions {
		bg := cBg
		switch {
		case sel:
			bg = rgb(0x323232)
		case r.click.Hovered() || r.gear.Hovered() || menuOpen:
			bg = rgb(0x2d2d2d)
		}
		fillRRect(gtx.Ops, image.Rectangle{Max: sz}, gtx.Dp(4), bg)
		if sel {
			fillRRect(gtx.Ops, image.Rect(0, gtx.Dp(12), gtx.Dp(3), h-gtx.Dp(12)), gtx.Dp(2), cAccent)
		}
		hand(gtx)
		return layout.Dimensions{Size: sz}
	})

	pad := gtx.Dp(10)
	// Car icon box.
	o := op.Offset(image.Pt(pad, (h-gtx.Dp(32))/2)).Push(gtx.Ops)
	fillRRect(gtx.Ops, image.Rect(0, 0, gtx.Dp(32), gtx.Dp(32)), gtx.Dp(4), rgb(0x3a3a3a))
	op.Offset(image.Pt(gtx.Dp(7), gtx.Dp(7))).Add(gtx.Ops)
	drawIcon(gtx, icCar, 18, cText2)
	o.Pop()

	// Gear button in the row's top-right corner, visible on hover, on the selected row and while its menu is open.
	gs := gtx.Dp(28)
	gx := w - pad - gs
	o = op.Offset(image.Pt(gx, gtx.Dp(6))).Push(gtx.Ops)
	ggtx := gtx
	ggtx.Constraints = layout.Exact(image.Pt(gs, gs))
	r.gear.Layout(ggtx, func(gtx layout.Context) layout.Dimensions {
		show := sel || menuOpen || r.click.Hovered() || r.gear.Hovered() || gtx.Focused(&r.gear)
		if show {
			fg := cText3
			if r.gear.Hovered() || menuOpen {
				fillRRect(gtx.Ops, image.Rect(0, 0, gs, gs), gtx.Dp(4), cStroke)
				fg = cText
			}
			sc := scaleAt(gtx.Ops, image.Pt(gs, gs), 1)
			if r.gear.Pressed() {
				sc.Pop()
				sc = scaleAt(gtx.Ops, image.Pt(gs, gs), .92)
			}
			off := op.Offset(image.Pt((gs-gtx.Dp(16))/2, (gs-gtx.Dp(16))/2)).Push(gtx.Ops)
			drawIcon(gtx, icGear, 16, fg)
			off.Pop()
			sc.Pop()
			hand(gtx)
		}
		return layout.Dimensions{Size: image.Pt(gs, gs)}
	})
	if menuOpen {
		u.layoutMenu(gtx, image.Pt(gs, gs))
	}
	o.Pop()

	// Name and ID boxes.
	tx := pad + gtx.Dp(32) + gtx.Dp(10)
	o = op.Offset(image.Pt(tx, gtx.Dp(10))).Push(gtx.Ops)
	tgtx := gtx
	tgtx.Constraints = layout.Constraints{Max: image.Pt(gx-tx-gtx.Dp(4), h)}
	nd := u.label(tgtx, c.Name, 14, fontSemi, cText)
	op.Offset(image.Pt(0, nd.Size.Y+gtx.Dp(3))).Add(gtx.Ops)
	u.idCells(tgtx, c.ID, idSmall, sel, anim{})
	o.Pop()
	return layout.Dimensions{Size: sz}
}

// ---- main card ----

func (u *ui) layoutCard(gtx layout.Context) layout.Dimensions {
	sz := gtx.Constraints.Max
	fillRRect(gtx.Ops, image.Rectangle{Max: sz}, gtx.Dp(8), cStroke)
	fillRRect(gtx.Ops, image.Rectangle{Max: sz}.Inset(gtx.Dp(1)), gtx.Dp(7), cCard)
	gtx.Constraints.Min = sz
	return layout.Inset{Top: 20, Bottom: 20, Left: 24, Right: 24}.Layout(gtx, func(gtx layout.Context) layout.Dimensions {
		car, ok := u.selected()
		if !ok {
			return u.layoutEmpty(gtx)
		}
		return u.layoutMain(gtx, car)
	})
}

func (u *ui) layoutEmpty(gtx layout.Context) layout.Dimensions {
	if u.pairBtn2.Clicked(gtx) {
		u.openPair(gtx)
	}
	hint := "On the car, open Dev Tool → Remote → Pair PC,\nthen drop its QR screenshot here or paste the address."
	if !u.dropOK {
		hint = "On the car, open Dev Tool → Remote → Pair PC,\nthen paste its QR screenshot (Ctrl+V) or the address."
	}
	return layout.Center.Layout(gtx, func(gtx layout.Context) layout.Dimensions {
		return layout.Flex{Axis: layout.Vertical, Alignment: layout.Middle}.Layout(gtx,
			layout.Rigid(func(gtx layout.Context) layout.Dimensions { return drawIcon(gtx, icLink, 40, cText3) }),
			layout.Rigid(layout.Spacer{Height: 10}.Layout),
			layout.Rigid(func(gtx layout.Context) layout.Dimensions {
				return u.label(gtx, "No car paired yet", 18, fontSemi, cText)
			}),
			layout.Rigid(layout.Spacer{Height: 10}.Layout),
			layout.Rigid(func(gtx layout.Context) layout.Dimensions {
				return u.labelOpt(gtx, hint, 14, fontUI, cText2, 0, text.Middle)
			}),
			layout.Rigid(layout.Spacer{Height: 14}.Layout),
			layout.Rigid(func(gtx layout.Context) layout.Dimensions {
				return u.button(gtx, &u.pairBtn2, "Pair a car", btnAccent, true, 0, nil)
			}),
		)
	})
}

func (u *ui) layoutMain(gtx layout.Context, car carView) layout.Dimensions {
	u.cmdDrawn = ""
	if u.connect.Clicked(gtx) {
		u.doConnect(gtx)
	}
	if u.term.Clicked(gtx) {
		u.doTerm()
	}
	if u.viewBtn.Clicked(gtx) {
		u.openViewer()
	}
	if u.copyBtn.Clicked(gtx) {
		u.copyCmd(gtx)
	}
	return layout.Flex{Axis: layout.Vertical}.Layout(gtx,
		layout.Rigid(func(gtx layout.Context) layout.Dimensions {
			return layout.Flex{Alignment: layout.Middle}.Layout(gtx,
				layout.Rigid(func(gtx layout.Context) layout.Dimensions {
					gtx.Constraints.Max.X = gtx.Dp(260)
					return u.label(gtx, car.Name, 20, fontSemi, cText)
				}),
				layout.Rigid(layout.Spacer{Width: 14}.Layout),
				layout.Rigid(func(gtx layout.Context) layout.Dimensions {
					return u.idCells(gtx, car.ID, idBig, false, u.hdr)
				}),
			)
		}),
		layout.Rigid(func(gtx layout.Context) layout.Dimensions {
			return layout.Inset{Top: 6}.Layout(gtx, func(gtx layout.Context) layout.Dimensions {
				return u.label(gtx, u.sub, 14, fontUI, cText2)
			})
		}),
		layout.Rigid(func(gtx layout.Context) layout.Dimensions {
			return layout.Inset{Top: 20, Bottom: 4}.Layout(gtx, u.layoutFlow)
		}),
		layout.Rigid(func(gtx layout.Context) layout.Dimensions {
			return layout.Inset{Top: 18}.Layout(gtx, func(gtx layout.Context) layout.Dimensions {
				return layout.Flex{Axis: layout.Vertical}.Layout(gtx,
					layout.Rigid(func(gtx layout.Context) layout.Dimensions {
						return u.label(gtx, "Code from the car", 14, fontSemi, cText)
					}),
					layout.Rigid(layout.Spacer{Height: 8}.Layout),
					layout.Rigid(u.layoutCode),
					layout.Rigid(layout.Spacer{Height: 8}.Layout),
					layout.Rigid(func(gtx layout.Context) layout.Dimensions {
						return u.label(gtx, "The code changes every 45 seconds and works once. Paste works too.", 12, fontUI, cText3)
					}),
				)
			})
		}),
		layout.Rigid(func(gtx layout.Context) layout.Dimensions {
			if u.msg.kind == "" {
				return layout.Dimensions{}
			}
			return layout.Inset{Top: 14}.Layout(gtx, func(gtx layout.Context) layout.Dimensions {
				return u.noteBox(gtx, u.msg)
			})
		}),
		layout.Flexed(1, func(gtx layout.Context) layout.Dimensions {
			return layout.Dimensions{Size: gtx.Constraints.Min}
		}),
		layout.Rigid(func(gtx layout.Context) layout.Dimensions {
			if !u.termOK() {
				return layout.Dimensions{}
			}
			return layout.Inset{Bottom: 10}.Layout(gtx, u.layoutCmd)
		}),
		layout.Rigid(func(gtx layout.Context) layout.Dimensions {
			return layout.E.Layout(gtx, func(gtx layout.Context) layout.Dimensions {
				if !u.busy {
					return u.button(gtx, &u.connect, "Connect", btnAccent, u.code.full() && u.code.clearAt.IsZero(), 96, nil)
				}
				return layout.Flex{Alignment: layout.Middle}.Layout(gtx,
					layout.Rigid(func(gtx layout.Context) layout.Dimensions {
						return u.button(gtx, &u.term, "Open Terminal", btnPlain, u.termOK(), 0, icTerm)
					}),
					layout.Rigid(layout.Spacer{Width: 8}.Layout),
					layout.Rigid(func(gtx layout.Context) layout.Dimensions {
						return u.button(gtx, &u.viewBtn, "Car viewer", btnAccent, u.flow >= 3, 0, icViewer)
					}),
					layout.Rigid(layout.Spacer{Width: 8}.Layout),
					layout.Rigid(func(gtx layout.Context) layout.Dimensions {
						return u.button(gtx, &u.connect, "Disconnect", btnDanger, true, 96, nil)
					}),
				)
			})
		}),
	)
}

// layoutCmd draws the session's adb command in monospace with a small Copy button, right-aligned
// above the button row. It only exists while adb is attached.
func (u *ui) layoutCmd(gtx layout.Context) layout.Dimensions {
	u.cmdDrawn = adbShellCmd(u.target)
	defer paintOpacity(gtx, easeOut(u.cmdIn.at(gtx, 0))).Pop()
	return layout.E.Layout(gtx, func(gtx layout.Context) layout.Dimensions {
		m := op.Record(gtx.Ops)
		d := layout.Inset{Left: 12, Right: 3, Top: 3, Bottom: 3}.Layout(gtx, func(gtx layout.Context) layout.Dimensions {
			return layout.Flex{Alignment: layout.Middle}.Layout(gtx,
				layout.Rigid(func(gtx layout.Context) layout.Dimensions {
					return u.label(gtx, u.cmdDrawn, 13, fontMono, cText2)
				}),
				layout.Rigid(layout.Spacer{Width: 10}.Layout),
				layout.Rigid(u.copyButton),
			)
		})
		call := m.Stop()
		r := image.Rectangle{Max: d.Size}
		fillRRect(gtx.Ops, r, gtx.Dp(4), cStroke)
		fillRRect(gtx.Ops, r.Inset(gtx.Dp(1)), gtx.Dp(3), cCell)
		call.Add(gtx.Ops)
		return d
	})
}

// copyButton is the small 26 dp Copy button; it turns into an orange "Copied" for 1.5 s.
func (u *ui) copyButton(gtx layout.Context) layout.Dimensions {
	done := u.copied.at(gtx, 0) < 1
	label, ic, fg := "Copy", icCopy, cText
	if done {
		label, ic, fg = "Copied", icChecked, cAccent
	}
	b := &u.copyBtn
	return b.Layout(gtx, func(gtx layout.Context) layout.Dimensions {
		m := op.Record(gtx.Ops)
		lgtx := gtx
		lgtx.Constraints.Min = image.Point{}
		ld := u.label(lgtx, label, 12, fontUI, fg)
		lcall := m.Stop()
		h, icw := gtx.Dp(26), gtx.Dp(14)+gtx.Dp(6)
		w := max(ld.Size.X+icw+gtx.Dp(20), gtx.Dp(76))
		sz := image.Pt(w, h)
		if b.Pressed() {
			defer scaleAt(gtx.Ops, sz, .96).Pop()
		}
		bg := rgb(0x2d2d2d)
		if b.Hovered() {
			bg = rgb(0x353535)
		}
		fillRRect(gtx.Ops, image.Rectangle{Max: sz}, gtx.Dp(3), cStroke2)
		fillRRect(gtx.Ops, image.Rectangle{Max: sz}.Inset(gtx.Dp(1)), gtx.Dp(2), bg)
		if gtx.Focused(b) {
			border(gtx.Ops, image.Rectangle{Max: sz}, gtx.Dp(3), gtx.Dp(2), cText)
		}
		x := (w - ld.Size.X - icw) / 2
		o := op.Offset(image.Pt(x, (h-gtx.Dp(14))/2)).Push(gtx.Ops)
		drawIcon(gtx, ic, 14, fg)
		o.Pop()
		o = op.Offset(image.Pt(x+icw, (h-ld.Size.Y)/2)).Push(gtx.Ops)
		lcall.Add(gtx.Ops)
		o.Pop()
		hand(gtx)
		return layout.Dimensions{Size: sz}
	})
}

// noteBox draws the info or error box with its icon.
func (u *ui) noteBox(gtx layout.Context, n note) layout.Dimensions {
	bg, bd, fg, ic := rgb(0x2a3340), rgb(0x3c4d63), rgb(0xd6e6ff), icInfo
	if n.kind == "err" {
		bg, bd, fg, ic = rgb(0x442726), rgb(0x6b3a3f), rgb(0xffd7d9), icWarn
	}
	gtx.Constraints.Min.X = gtx.Constraints.Max.X
	m := op.Record(gtx.Ops)
	d := layout.Inset{Top: 10, Bottom: 10, Left: 12, Right: 12}.Layout(gtx, func(gtx layout.Context) layout.Dimensions {
		return layout.Flex{Alignment: layout.Start}.Layout(gtx,
			layout.Rigid(func(gtx layout.Context) layout.Dimensions {
				return layout.Inset{Top: 1}.Layout(gtx, func(gtx layout.Context) layout.Dimensions {
					return drawIcon(gtx, ic, 16, fg)
				})
			}),
			layout.Rigid(layout.Spacer{Width: 10}.Layout),
			layout.Flexed(1, func(gtx layout.Context) layout.Dimensions {
				return u.labelOpt(gtx, n.text, 13, fontUI, fg, 0, text.Start)
			}),
		)
	})
	call := m.Stop()
	r := image.Rectangle{Max: d.Size}
	fillRRect(gtx.Ops, r, gtx.Dp(4), bd)
	fillRRect(gtx.Ops, r.Inset(gtx.Dp(1)), gtx.Dp(3), bg)
	call.Add(gtx.Ops)
	return d
}

// layoutFlow draws This PC -> Tunnel -> Code gate -> Car ADB. Nodes up to u.flow are lit orange.
func (u *ui) layoutFlow(gtx layout.Context) layout.Dimensions {
	nodes := []struct {
		ic   *widget.Icon
		name string
	}{{icLaptop, "This PC"}, {icTunnel, "Tunnel"}, {icLock, "Code gate"}, {icCar, "Car ADB"}}
	nw, cs := gtx.Dp(72), gtx.Dp(36)
	w := gtx.Constraints.Max.X
	link := (w - 4*nw) / 3
	h := cs + gtx.Dp(6) + gtx.Dp(16)
	for i, n := range nodes {
		x := i * (nw + link)
		lit := i <= u.flow
		bad := i == u.bad
		if i < 3 {
			c := rgb(0x444444)
			if i < u.flow {
				c = cAccent
			}
			fillRect(gtx.Ops, image.Rect(x+nw-gtx.Dp(8), cs/2-gtx.Dp(1), x+nw+link+gtx.Dp(8), cs/2+gtx.Dp(1)), c)
		}
		ring, fg, txt := rgb(0x555555), cText3, cText3
		fill := cCard
		if lit {
			ring, fg, txt, fill = cAccent, cAccent, cText, mix(cCard, cAccent, .12)
		}
		if bad {
			ring, fg = cBad, cBad
		}
		o := op.Offset(image.Pt(x+(nw-cs)/2, 0)).Push(gtx.Ops)
		cr := image.Rect(0, 0, cs, cs)
		fillRRect(gtx.Ops, cr, cs/2, ring)
		fillRRect(gtx.Ops, cr.Inset(gtx.Dp(2)), cs/2-gtx.Dp(2), fill)
		op.Offset(image.Pt((cs-gtx.Dp(18))/2, (cs-gtx.Dp(18))/2)).Add(gtx.Ops)
		drawIcon(gtx, n.ic, 18, fg)
		o.Pop()
		o = op.Offset(image.Pt(x, cs+gtx.Dp(6))).Push(gtx.Ops)
		lgtx := gtx
		lgtx.Constraints = layout.Constraints{Min: image.Pt(nw, 0), Max: image.Pt(nw, gtx.Dp(20))}
		u.labelOpt(lgtx, n.name, 12, fontUI, txt, 1, text.Middle)
		o.Pop()
	}
	return layout.Dimensions{Size: image.Pt(w, h)}
}

// ---- code boxes ----

// codeEntry is the six-digit code: one focusable handler for all boxes, cur is the box that takes
// the next digit. Digits arrive as key.EditEvent (layout independent); keys move and delete.
type codeEntry struct {
	d       [6]byte // '0'..'9', 0 = empty
	cur     int
	pop     [6]anim
	wave    anim
	shake   anim
	bad     anim
	clearAt time.Time // when the boxes empty after a refusal
	click   [6]gesture.Click
	bar     anim // the accent bar gliding to the current box
	barX0   int
	barX1   int
}

func (c *codeEntry) value() string {
	var b strings.Builder
	for _, d := range c.d {
		if d == 0 {
			return b.String()
		}
		b.WriteByte(d)
	}
	return b.String()
}

func (c *codeEntry) full() bool { return len(c.value()) == 6 }

func (c *codeEntry) clearNow() {
	c.d = [6]byte{}
	c.cur = 0
	c.clearAt = time.Time{}
}

func (c *codeEntry) reset() {
	c.clearNow()
	c.pop = [6]anim{}
	c.wave, c.shake, c.bad = anim{}, anim{}, anim{}
}

func (c *codeEntry) reject(now time.Time) {
	c.shake.start(now, 260*time.Millisecond)
	c.bad.start(now, 600*time.Millisecond)
	c.clearAt = now.Add(600 * time.Millisecond)
}

func (u *ui) typeDigit(gtx layout.Context, d byte, delay time.Duration) {
	c := &u.code
	if !c.clearAt.IsZero() {
		c.clearNow() // typing during the red flash starts a fresh code
	}
	was := c.full()
	c.d[c.cur] = d
	c.pop[c.cur].start(gtx.Now.Add(delay), 240*time.Millisecond)
	if c.cur < 5 {
		c.cur++
	}
	if u.bad >= 0 || u.msg.kind == "err" {
		u.bad = -1
		u.msg = note{}
	}
	if c.full() && !was {
		c.wave.start(gtx.Now.Add(delay+60*time.Millisecond), 260*time.Millisecond)
	}
}

func (u *ui) pasteCode(gtx layout.Context, s string) {
	var digits []byte
	for i := 0; i < len(s); i++ {
		if s[i] >= '0' && s[i] <= '9' {
			digits = append(digits, s[i])
		}
	}
	if len(digits) >= 6 {
		u.code.cur = 0
		u.code.d = [6]byte{}
		digits = digits[:6]
	}
	for i, d := range digits {
		if u.code.d[u.code.cur] != 0 && u.code.cur == 5 {
			break
		}
		u.typeDigit(gtx, d, time.Duration(i)*35*time.Millisecond)
	}
}

func (u *ui) codeKeys(gtx layout.Context) {
	c := &u.code
	for {
		ev, ok := gtx.Event(
			key.FocusFilter{Target: c},
			transfer.TargetFilter{Target: c, Type: "application/text"},
			key.Filter{Focus: c, Name: key.NameDeleteBackward},
			key.Filter{Focus: c, Name: key.NameDeleteForward},
			key.Filter{Focus: c, Name: key.NameLeftArrow},
			key.Filter{Focus: c, Name: key.NameRightArrow},
			key.Filter{Focus: c, Name: key.NameHome},
			key.Filter{Focus: c, Name: key.NameEnd},
			key.Filter{Focus: c, Name: key.NameReturn},
			key.Filter{Focus: c, Name: key.NameEnter},
			key.Filter{Focus: c, Name: "V", Required: key.ModShortcut},
		)
		if !ok {
			break
		}
		switch e := ev.(type) {
		case key.EditEvent:
			for _, r := range e.Text {
				if r >= '0' && r <= '9' {
					u.typeDigit(gtx, byte(r), 0)
				}
			}
		case transfer.DataEvent:
			r := e.Open()
			b, _ := io.ReadAll(io.LimitReader(r, 256))
			r.Close()
			u.pasteCode(gtx, string(b))
		case key.Event:
			if e.State != key.Press {
				continue
			}
			switch e.Name {
			case key.NameDeleteBackward:
				if c.d[c.cur] == 0 && c.cur > 0 {
					c.cur--
				}
				c.d[c.cur] = 0
			case key.NameDeleteForward:
				c.d[c.cur] = 0
			case key.NameLeftArrow:
				c.cur = max(0, c.cur-1)
			case key.NameRightArrow:
				c.cur = min(5, c.cur+1)
			case key.NameHome:
				c.cur = 0
			case key.NameEnd:
				c.cur = 5
			case key.NameReturn, key.NameEnter:
				if c.full() && c.clearAt.IsZero() {
					u.doConnect(gtx)
				}
			case "V":
				gtx.Execute(clipboard.ReadCmd{Tag: c})
			}
		}
	}
}

func (u *ui) layoutCode(gtx layout.Context) layout.Dimensions {
	c := &u.code
	enabled := !u.busy && u.modal.kind == modalNone
	if !c.clearAt.IsZero() {
		if gtx.Now.Before(c.clearAt) {
			gtx.Execute(op.InvalidateCmd{At: c.clearAt})
		} else {
			c.clearNow()
		}
	}
	cw, ch, gap := gtx.Dp(40), gtx.Dp(48), gtx.Dp(8)
	xs := make([]int, 6)
	x := 0
	for i := range xs {
		if i == 3 {
			x += gap
		}
		xs[i] = x
		x += cw + gap
	}
	total := image.Pt(x-gap, ch)
	if enabled {
		for i := range c.click {
			for {
				e, ok := c.click[i].Update(gtx.Source)
				if !ok {
					break
				}
				if e.Kind == gesture.KindPress {
					c.cur = i
					gtx.Execute(key.FocusCmd{Tag: c})
				}
			}
		}
		u.codeKeys(gtx)
	}
	// The handler area covers all six boxes; it is what holds keyboard focus.
	area := clip.Rect{Max: total}.Push(gtx.Ops)
	event.Op(gtx.Ops, c)
	area.Pop()
	if enabled && u.focus > 0 {
		u.focus--
		if gtx.Focused(c) {
			u.focus = 0
		} else {
			gtx.Execute(key.FocusCmd{Tag: c})
			gtx.Execute(op.InvalidateCmd{})
		}
	}
	focused := enabled && gtx.Focused(c)

	sx := int(shakeX(c.shake.at(gtx, 0)) * float32(gtx.Dp(1)))
	defer op.Offset(image.Pt(sx, 0)).Push(gtx.Ops).Pop()
	if !enabled {
		defer paintOpacity(gtx, .5).Pop()
	}
	badP := c.bad.at(gtx, 0)
	for i := 0; i < 6; i++ {
		sz := image.Pt(cw, ch)
		dy := waveY(c.wave.at(gtx, time.Duration(i)*45*time.Millisecond)) * float32(gtx.Dp(1))
		o := op.Offset(image.Pt(xs[i], int(dy))).Push(gtx.Ops)
		sc := scaleAt(gtx.Ops, sz, popScale(c.pop[i].at(gtx, 0)))
		filled := c.d[i] != 0
		bg, bd, bottom := cCell, cStroke2, rgb(0x6a6a6a)
		switch {
		case filled:
			bg, bd, bottom = rgb(0x262320), rgb(0x5a4a3e), cAccent
		case focused && i == c.cur:
			bg = rgb(0x191919)
		}
		if badP < 1 {
			bottom = cBad
			flash := float32(.2)
			if badP > .4 {
				flash = .2 * (1 - (badP-.4)/.6)
			}
			bg = mix(bg, cBad, flash)
		}
		fieldBox(gtx.Ops, sz, gtx.Dp(4), gtx.Dp(1), gtx.Dp(2), bg, bd, bottom)
		if filled {
			cgtx := gtx
			cgtx.Constraints = layout.Exact(sz)
			layout.Center.Layout(cgtx, func(gtx layout.Context) layout.Dimensions {
				return u.label(gtx, string(rune(c.d[i])), 22, fontMono, cText)
			})
		}
		sc.Pop()
		if enabled {
			a := clip.Rect{Max: sz}.Push(gtx.Ops)
			c.click[i].Add(gtx.Ops)
			hand(gtx)
			a.Pop()
		}
		o.Pop()
	}
	// One accent bar glides between boxes (240 ms, in-out).
	if focused {
		if xs[c.cur] != c.barX1 {
			cur := lerp(float32(c.barX0), float32(c.barX1), easeInOut(c.bar.at(gtx, 0)))
			c.barX0, c.barX1 = int(cur), xs[c.cur]
			c.bar.start(gtx.Now, 240*time.Millisecond)
		}
		bx := int(lerp(float32(c.barX0), float32(c.barX1), easeInOut(c.bar.at(gtx, 0))))
		fillRRect(gtx.Ops, image.Rect(bx, ch-gtx.Dp(2), bx+cw, ch), gtx.Dp(1), cAccent)
	}
	return layout.Dimensions{Size: total}
}
