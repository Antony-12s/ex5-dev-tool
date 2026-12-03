package main

import (
	"image"
	"image/color"
	"math"
	"time"

	"gioui.org/f32"
	"gioui.org/font"
	"gioui.org/io/pointer"
	"gioui.org/layout"
	"gioui.org/op"
	"gioui.org/op/clip"
	"gioui.org/op/paint"
	"gioui.org/text"
	"gioui.org/unit"
	"gioui.org/widget"
	"golang.org/x/exp/shiny/materialdesign/icons"
)

// Palette of the approved mockup (Windows 11 dark, Dev Tool orange).
var (
	cBg      = rgb(0x202020)
	cCard    = rgb(0x2b2b2b)
	cStroke  = rgb(0x3d3d3d)
	cStroke2 = rgb(0x4a4a4a)
	cText    = rgb(0xffffff)
	cText2   = rgb(0xc5c5c5)
	cText3   = rgb(0x8a8a8a)
	cAccent  = rgb(0xff8a3d)
	cBad     = rgb(0xff99a4)
	cCell    = rgb(0x1f1f1f)
)

func rgb(c uint32) color.NRGBA {
	return color.NRGBA{R: uint8(c >> 16), G: uint8(c >> 8), B: uint8(c), A: 0xff}
}

func argb(c uint32) color.NRGBA {
	return color.NRGBA{A: uint8(c >> 24), R: uint8(c >> 16), G: uint8(c >> 8), B: uint8(c)}
}

func icon(data []byte) *widget.Icon {
	ic, err := widget.NewIcon(data)
	if err != nil {
		panic(err)
	}
	return ic
}

var (
	icLaptop  = icon(icons.HardwareLaptop)
	icTunnel  = icon(icons.ActionSwapHoriz)
	icLock    = icon(icons.ActionLock)
	icCar     = icon(icons.MapsDirectionsCar)
	icGear    = icon(icons.ActionSettings)
	icEdit    = icon(icons.EditorModeEdit)
	icDelete  = icon(icons.ActionDelete)
	icAdd     = icon(icons.ContentAdd)
	icDown    = icon(icons.FileFileDownload)
	icInfo    = icon(icons.ActionInfoOutline)
	icWarn    = icon(icons.AlertWarning)
	icLink    = icon(icons.ContentLink)
	icChecked = icon(icons.ActionCheckCircle)
	icTerm    = icon(icons.HardwareKeyboardArrowRight)
	icViewer  = icon(icons.HardwareCast)
	icCopy    = icon(icons.ContentContentCopy)
	icPort    = icon(icons.ActionSettingsEthernet)
)

// ---- motion ----

// anim is a one-shot animation; the zero value counts as finished.
type anim struct {
	t0  time.Time
	dur time.Duration
}

func (a *anim) start(now time.Time, d time.Duration) { a.t0, a.dur = now, d }

// at returns the linear progress 0..1 after delay, and keeps frames coming until it reaches 1.
func (a anim) at(gtx layout.Context, delay time.Duration) float32 {
	if a.t0.IsZero() || a.dur <= 0 {
		return 1
	}
	p := float32(gtx.Now.Sub(a.t0)-delay) / float32(a.dur)
	if p < 1 {
		gtx.Execute(op.InvalidateCmd{})
	}
	return clamp(p)
}

func clamp(p float32) float32 { return float32(math.Max(0, math.Min(1, float64(p)))) }

// easeOut approximates cubic-bezier(.23,1,.32,1), the mockup's enter curve.
func easeOut(t float32) float32 { return 1 - float32(math.Pow(float64(1-t), 4)) }

// easeInOut approximates cubic-bezier(.77,0,.175,1), the mockup's move curve.
func easeInOut(t float32) float32 {
	if t < .5 {
		return 8 * t * t * t * t
	}
	return 1 - float32(math.Pow(float64(-2*t+2), 4))/2
}

func lerp(a, b, t float32) float32 { return a + (b-a)*t }

// popScale: .9 -> 1.07 -> 1, the digit "pop".
func popScale(t float32) float32 {
	if t < .6 {
		return lerp(.9, 1.07, easeOut(t/.6))
	}
	return lerp(1.07, 1, easeOut((t-.6)/.4))
}

// waveY: up 6 dp and back.
func waveY(t float32) float32 {
	if t < .35 {
		return -6 * easeOut(t/.35)
	}
	return -6 * (1 - easeOut((t-.35)/.65))
}

// shakeX follows the keyframes 25% -6, 50% +5, 75% -3.
func shakeX(t float32) float32 {
	keys := []float32{0, -6, 5, -3, 0}
	if t >= 1 {
		return 0
	}
	i := int(t * 4)
	return lerp(keys[i], keys[i+1], t*4-float32(i))
}

func withAlpha(c color.NRGBA, a float32) color.NRGBA {
	c.A = uint8(float32(c.A) * clamp(a))
	return c
}

func mix(a, b color.NRGBA, t float32) color.NRGBA {
	t = clamp(t)
	f := func(x, y uint8) uint8 { return uint8(lerp(float32(x), float32(y), t)) }
	return color.NRGBA{R: f(a.R, b.R), G: f(a.G, b.G), B: f(a.B, b.B), A: f(a.A, b.A)}
}

// scaleAt pushes a scale around the centre of a box of size sz.
func scaleAt(ops *op.Ops, sz image.Point, s float32) op.TransformStack {
	c := f32.Pt(float32(sz.X)/2, float32(sz.Y)/2)
	return op.Affine(f32.Affine2D{}.Scale(c, f32.Pt(s, s))).Push(ops)
}

// scaleAround scales by s around the point (x, y).
func scaleAround(x, y, s float32) f32.Affine2D {
	return f32.Affine2D{}.Scale(f32.Pt(x, y), f32.Pt(s, s))
}

// ---- shapes ----

func fillRect(ops *op.Ops, r image.Rectangle, c color.NRGBA) {
	defer clip.Rect(r).Push(ops).Pop()
	paint.Fill(ops, c)
}

func fillRRect(ops *op.Ops, r image.Rectangle, rad int, c color.NRGBA) {
	defer clip.UniformRRect(r, rad).Push(ops).Pop()
	paint.Fill(ops, c)
}

// fieldBox draws the Fluent input look: 1 px border, a thicker bottom border, rounded corners.
func fieldBox(ops *op.Ops, sz image.Point, rad, bw, bb int, bg, border, bottom color.NRGBA) {
	outer := clip.UniformRRect(image.Rectangle{Max: sz}, rad).Push(ops)
	paint.Fill(ops, border)
	if bottom != border {
		fillRect(ops, image.Rect(0, sz.Y-bb, sz.X, sz.Y), bottom)
	}
	ir := rad - bw
	if ir < 0 {
		ir = 0
	}
	fillRRect(ops, image.Rect(bw, bw, sz.X-bw, sz.Y-bb), ir, bg)
	outer.Pop()
}

// border draws an outline of width w by painting the ring between two rounded rects.
func border(ops *op.Ops, r image.Rectangle, rad, w int, c color.NRGBA) {
	var p clip.Path
	p.Begin(ops)
	addRRect(&p, r, float32(rad))
	in := r.Inset(w)
	addRRectRev(&p, in, float32(rad-w))
	defer clip.Outline{Path: p.End()}.Op().Push(ops).Pop()
	paint.Fill(ops, c)
}

// addRRect adds a clockwise rounded rectangle to p.
func addRRect(p *clip.Path, r image.Rectangle, rad float32) {
	x0, y0, x1, y1 := float32(r.Min.X), float32(r.Min.Y), float32(r.Max.X), float32(r.Max.Y)
	if rad < 0 {
		rad = 0
	}
	k := rad * 0.5523 // cubic approximation of a quarter circle
	p.MoveTo(f32.Pt(x0+rad, y0))
	p.LineTo(f32.Pt(x1-rad, y0))
	p.CubeTo(f32.Pt(x1-rad+k, y0), f32.Pt(x1, y0+rad-k), f32.Pt(x1, y0+rad))
	p.LineTo(f32.Pt(x1, y1-rad))
	p.CubeTo(f32.Pt(x1, y1-rad+k), f32.Pt(x1-rad+k, y1), f32.Pt(x1-rad, y1))
	p.LineTo(f32.Pt(x0+rad, y1))
	p.CubeTo(f32.Pt(x0+rad-k, y1), f32.Pt(x0, y1-rad+k), f32.Pt(x0, y1-rad))
	p.LineTo(f32.Pt(x0, y0+rad))
	p.CubeTo(f32.Pt(x0, y0+rad-k), f32.Pt(x0+rad-k, y0), f32.Pt(x0+rad, y0))
	p.Close()
}

// addRRectRev adds the same shape counter-clockwise, which cuts a hole with the non-zero rule.
func addRRectRev(p *clip.Path, r image.Rectangle, rad float32) {
	x0, y0, x1, y1 := float32(r.Min.X), float32(r.Min.Y), float32(r.Max.X), float32(r.Max.Y)
	if rad < 0 {
		rad = 0
	}
	k := rad * 0.5523
	p.MoveTo(f32.Pt(x0+rad, y0))
	p.CubeTo(f32.Pt(x0+rad-k, y0), f32.Pt(x0, y0+rad-k), f32.Pt(x0, y0+rad))
	p.LineTo(f32.Pt(x0, y1-rad))
	p.CubeTo(f32.Pt(x0, y1-rad+k), f32.Pt(x0+rad-k, y1), f32.Pt(x0+rad, y1))
	p.LineTo(f32.Pt(x1-rad, y1))
	p.CubeTo(f32.Pt(x1-rad+k, y1), f32.Pt(x1, y1-rad+k), f32.Pt(x1, y1-rad))
	p.LineTo(f32.Pt(x1, y0+rad))
	p.CubeTo(f32.Pt(x1, y0+rad-k), f32.Pt(x1-rad+k, y0), f32.Pt(x1-rad, y0))
	p.Close()
}

// dashedBorder draws the drop zone outline: dashes on the straight edges, solid corners.
func dashedBorder(ops *op.Ops, sz image.Point, rad, w, dash, gap int, c color.NRGBA) {
	// Corners: a ring clipped to the four corner squares.
	for _, q := range []image.Rectangle{
		image.Rect(0, 0, rad, rad), image.Rect(sz.X-rad, 0, sz.X, rad),
		image.Rect(0, sz.Y-rad, rad, sz.Y), image.Rect(sz.X-rad, sz.Y-rad, sz.X, sz.Y),
	} {
		st := clip.Rect(q).Push(ops)
		border(ops, image.Rectangle{Max: sz}, rad, w, c)
		st.Pop()
	}
	for x := rad + gap/2; x < sz.X-rad; x += dash + gap {
		e := min(x+dash, sz.X-rad)
		fillRect(ops, image.Rect(x, 0, e, w), c)
		fillRect(ops, image.Rect(x, sz.Y-w, e, sz.Y), c)
	}
	for y := rad + gap/2; y < sz.Y-rad; y += dash + gap {
		e := min(y+dash, sz.Y-rad)
		fillRect(ops, image.Rect(0, y, w, e), c)
		fillRect(ops, image.Rect(sz.X-w, y, sz.X, e), c)
	}
}

// shadow fakes a soft drop shadow with a few translucent rounded rects.
func shadow(ops *op.Ops, r image.Rectangle, rad, spread int) {
	for i := spread; i > 0; i -= max(1, spread/4) {
		a := uint8(28 * (spread - i + 1) / spread)
		fillRRect(ops, r.Inset(-i).Add(image.Pt(0, i/2)), rad+i, color.NRGBA{A: a})
	}
}

// ---- text and icons ----

func (u *ui) label(gtx layout.Context, s string, size unit.Sp, f font.Font, c color.NRGBA) layout.Dimensions {
	return u.labelOpt(gtx, s, size, f, c, 1, text.Start)
}

func (u *ui) labelOpt(gtx layout.Context, s string, size unit.Sp, f font.Font, c color.NRGBA, lines int, al text.Alignment) layout.Dimensions {
	m := op.Record(gtx.Ops)
	paint.ColorOp{Color: c}.Add(gtx.Ops)
	mat := m.Stop()
	l := widget.Label{MaxLines: lines, Alignment: al}
	if lines == 1 {
		l.Truncator = "…"
	}
	return l.Layout(gtx, u.shaper, f, size, s, mat)
}

func drawIcon(gtx layout.Context, ic *widget.Icon, size unit.Dp, c color.NRGBA) layout.Dimensions {
	s := gtx.Dp(size)
	gtx.Constraints = layout.Exact(image.Pt(s, s))
	return ic.Layout(gtx, c)
}

func hand(gtx layout.Context) { pointer.CursorPointer.Add(gtx.Ops) }

// ---- buttons ----

type btnKind int

const (
	btnPlain btnKind = iota
	btnAccent
	btnDanger     // outline, red text (Disconnect)
	btnDangerFill // red fill (Delete)
)

// button draws a 32 dp Fluent button. Disabled buttons get no events.
func (u *ui) button(gtx layout.Context, b *widget.Clickable, label string, kind btnKind, enabled bool, minW unit.Dp, ic *widget.Icon) layout.Dimensions {
	if !enabled {
		gtx = gtx.Disabled()
	}
	return b.Layout(gtx, func(gtx layout.Context) layout.Dimensions {
		h := gtx.Dp(32)
		// Measure the label first so the box can wrap it.
		m := op.Record(gtx.Ops)
		lgtx := gtx
		lgtx.Constraints.Min = image.Point{}
		f := fontUI
		if kind == btnAccent || kind == btnDangerFill {
			f = fontSemi
		}
		bg, bd, fg := rgb(0x2d2d2d), cStroke2, cText
		hover := b.Hovered() && enabled
		switch kind {
		case btnPlain:
			if hover {
				bg = rgb(0x353535)
			}
		case btnAccent:
			bg, bd, fg = cAccent, cAccent, rgb(0x1a1a1a)
			if hover {
				bg, bd = rgb(0xff9b57), rgb(0xff9b57)
			}
			if !enabled {
				bg, bd, fg = rgb(0x4a3a30), rgb(0x4a3a30), rgb(0x8a7a70)
			}
		case btnDanger:
			bd, fg = rgb(0x6b3a3f), cBad
			if hover {
				bg = rgb(0x353535)
			}
		case btnDangerFill:
			bg, bd = rgb(0xd13438), rgb(0xd13438)
			if hover {
				bg, bd = rgb(0xe04448), rgb(0xe04448)
			}
		}
		if !enabled && kind != btnAccent {
			fg = withAlpha(fg, .45)
			bd = withAlpha(bd, .45)
		}
		var icw int
		if ic != nil {
			icw = gtx.Dp(16) + gtx.Dp(8)
		}
		ld := u.label(lgtx, label, 14, f, fg)
		lcall := m.Stop()
		w := max(ld.Size.X+icw+gtx.Dp(28), gtx.Dp(minW), gtx.Constraints.Min.X)
		sz := image.Pt(w, h)
		if b.Pressed() && enabled {
			defer scaleAt(gtx.Ops, sz, .97).Pop()
		}
		fillRRect(gtx.Ops, image.Rectangle{Max: sz}, gtx.Dp(4), bd)
		fillRRect(gtx.Ops, image.Rectangle{Max: sz}.Inset(gtx.Dp(1)), gtx.Dp(3), bg)
		if gtx.Focused(b) {
			// Keyboard focus: a white ring on the edge (Clickable clips drawing to the button).
			border(gtx.Ops, image.Rectangle{Max: sz}, gtx.Dp(4), gtx.Dp(2), cText)
		}
		x := (w - ld.Size.X - icw) / 2
		if ic != nil {
			st := op.Offset(image.Pt(x, (h-gtx.Dp(16))/2)).Push(gtx.Ops)
			drawIcon(gtx, ic, 16, fg)
			st.Pop()
			x += icw
		}
		st := op.Offset(image.Pt(x, (h-ld.Size.Y)/2)).Push(gtx.Ops)
		lcall.Add(gtx.Ops)
		st.Pop()
		if enabled {
			hand(gtx)
		}
		return layout.Dimensions{Size: sz}
	})
}

// ---- Device ID boxes ----

type idStyle struct {
	w, h, gap, dash unit.Dp
	rad             unit.Dp
	size            unit.Sp
	fg, bottom      color.NRGBA
}

var (
	idSmall = idStyle{w: 14, h: 18, gap: 2, dash: 8, rad: 3, size: 11, fg: cText2, bottom: rgb(0x5a5a5a)}
	idBig   = idStyle{w: 26, h: 34, gap: 5, dash: 12, rad: 4, size: 16, fg: cText, bottom: rgb(0x6a6a6a)}
)

// idCells draws a Device ID as eight character boxes with a dash after four. An empty id draws
// dim empty slots. fill staggers the characters in (30 ms apart); accent marks the selected car.
func (u *ui) idCells(gtx layout.Context, id string, st idStyle, accent bool, fill anim) layout.Dimensions {
	chars := []rune(id)
	w, h, gap := gtx.Dp(st.w), gtx.Dp(st.h), gtx.Dp(st.gap)
	x := 0
	for i := 0; i < 8; i++ {
		if i == 4 {
			dw := gtx.Dp(st.dash)
			dgtx := gtx
			dgtx.Constraints = layout.Exact(image.Pt(dw, h))
			o := op.Offset(image.Pt(x, 0)).Push(gtx.Ops)
			layout.Center.Layout(dgtx, func(gtx layout.Context) layout.Dimensions {
				return u.label(gtx, "–", st.size, fontMono, cText3)
			})
			o.Pop()
			x += dw + gap
		}
		ci := i
		if i >= 4 {
			ci = i + 1 // skip the dash in "XXXX-XXXX"
		}
		sz := image.Pt(w, h)
		o := op.Offset(image.Pt(x, 0)).Push(gtx.Ops)
		if len(chars) != 9 {
			fieldBox(gtx.Ops, sz, gtx.Dp(st.rad), gtx.Dp(1), gtx.Dp(2), rgb(0x1a1a1a), rgb(0x333333), rgb(0x444444))
		} else {
			p := easeOut(fill.at(gtx, time.Duration(i)*30*time.Millisecond))
			op.Offset(image.Pt(0, int((1-p)*float32(gtx.Dp(8))))).Add(gtx.Ops)
			sc := scaleAt(gtx.Ops, sz, .9+.1*p)
			fade := paintOpacity(gtx, p)
			bottom := st.bottom
			if accent {
				bottom = cAccent
			}
			fieldBox(gtx.Ops, sz, gtx.Dp(st.rad), gtx.Dp(1), gtx.Dp(2), cCell, cStroke2, bottom)
			cgtx := gtx
			cgtx.Constraints = layout.Exact(sz)
			layout.Center.Layout(cgtx, func(gtx layout.Context) layout.Dimensions {
				return u.label(gtx, string(chars[ci]), st.size, fontMono, st.fg)
			})
			fade.Pop()
			sc.Pop()
		}
		o.Pop()
		x += w + gap
	}
	return layout.Dimensions{Size: image.Pt(x-gap, h)}
}

func paintOpacity(gtx layout.Context, a float32) paint.OpacityStack {
	return paint.PushOpacity(gtx.Ops, clamp(a))
}
