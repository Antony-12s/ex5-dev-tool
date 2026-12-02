package main

import (
	"encoding/binary"
	"image"
	"testing"
)

// makeDIB packs img as a clipboard DIB. hsize is 40 (BITMAPINFOHEADER) or 124 (V5).
func makeDIB(img image.Image, bpp, hsize int, bitfields, topDown bool) []byte {
	b := img.Bounds()
	w, h := b.Dx(), b.Dy()
	stride := (w*bpp + 31) / 32 * 4
	extra := 0
	if bitfields && hsize == 40 {
		extra = 12
	}
	pal := 0
	if bpp == 8 {
		pal = 256 * 4
	}
	out := make([]byte, hsize+extra+pal+stride*h)
	le := binary.LittleEndian
	le.PutUint32(out[0:], uint32(hsize))
	le.PutUint32(out[4:], uint32(w))
	hh := int32(h)
	if topDown {
		hh = -hh
	}
	le.PutUint32(out[8:], uint32(hh))
	le.PutUint16(out[12:], 1)
	le.PutUint16(out[14:], uint16(bpp))
	if bitfields {
		le.PutUint32(out[16:], 3)
		// Masks sit right after a 40-byte header, or inside the V5 header at the same offset.
		le.PutUint32(out[40:], 0x00ff0000)
		le.PutUint32(out[44:], 0x0000ff00)
		le.PutUint32(out[48:], 0x000000ff)
	}
	off := hsize + extra
	if bpp == 8 {
		for i := 0; i < 256; i++ {
			out[off+i*4], out[off+i*4+1], out[off+i*4+2] = byte(i), byte(i), byte(i)
		}
		off += pal
	}
	for y := 0; y < h; y++ {
		row := h - 1 - y
		if topDown {
			row = y
		}
		p := out[off+row*stride:]
		for x := 0; x < w; x++ {
			r, g, bb, _ := img.At(b.Min.X+x, b.Min.Y+y).RGBA()
			switch bpp {
			case 8:
				p[x] = byte(r >> 8)
			case 24:
				p[x*3], p[x*3+1], p[x*3+2] = byte(bb>>8), byte(g>>8), byte(r>>8)
			case 32:
				// Alpha stays 0, like many clipboard bitmaps.
				p[x*4], p[x*4+1], p[x*4+2] = byte(bb>>8), byte(g>>8), byte(r>>8)
			}
		}
	}
	return out
}

func TestDecodeDIB(t *testing.T) {
	qr, err := decodeImage(qrPNG(t, "tcEXAMPLEADDRESS"))
	if err != nil {
		t.Fatal(err)
	}
	cases := []struct {
		name            string
		bpp, hsize      int
		bitfields, down bool
	}{
		{"24-bit bottom-up", 24, 40, false, false},
		{"32-bit BI_RGB alpha 0", 32, 40, false, false},
		{"32-bit bitfields", 32, 40, true, false},
		{"32-bit V5 top-down", 32, 124, true, true},
		{"8-bit palette (x/image/bmp)", 8, 40, false, false},
	}
	for _, tc := range cases {
		img, err := decodeDIB(makeDIB(qr, tc.bpp, tc.hsize, tc.bitfields, tc.down))
		if err != nil {
			t.Fatal(tc.name, err)
		}
		if c := solid(img, 0, 0); c.A != 255 || c.R != 255 {
			t.Fatalf("%s: corner pixel %v, want opaque white", tc.name, c)
		}
		if a, err := qrAddress(img); err != nil || a != "tcEXAMPLEADDRESS" {
			t.Fatal(tc.name, a, err)
		}
	}
}

func TestDecodeDIBRejectsJunk(t *testing.T) {
	for _, b := range [][]byte{nil, make([]byte, 20), make([]byte, 60)} {
		if _, err := decodeDIB(b); err == nil {
			t.Fatal("junk decoded", len(b))
		}
	}
	// Header claims more pixels than the buffer holds.
	qr, _ := decodeImage(qrPNG(t, "tcEXAMPLEADDRESS"))
	dib := makeDIB(qr, 24, 40, false, false)
	if _, err := decodeDIB(dib[:len(dib)/2]); err == nil {
		t.Fatal("truncated DIB decoded")
	}
}
