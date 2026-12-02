package main

import (
	"bytes"
	"encoding/binary"
	"errors"
	"image"
	"image/color"
	"math/bits"

	"golang.org/x/image/bmp"
)

// maxDIBBytes caps a clipboard bitmap. It is raw pixels, so it is far bigger than a PNG of the
// same screenshot (2560x1600 at 32 bits is 16 MB).
const maxDIBBytes = 128 << 20

// decodeDIB reads a packed DIB (BITMAPINFOHEADER or V4/V5 header followed by pixels), which is
// what CF_DIB and CF_DIBV5 hold on the Windows clipboard. 24- and 32-bit pictures are read here
// with alpha ignored: clipboard bitmaps often carry alpha 0 everywhere, which would make a QR
// code transparent. Other depths go through x/image/bmp behind a synthetic file header.
func decodeDIB(b []byte) (image.Image, error) {
	if len(b) < 40 {
		return nil, errNotImage
	}
	le := binary.LittleEndian
	hsize := int(le.Uint32(b[0:]))
	w := int(int32(le.Uint32(b[4:])))
	h := int(int32(le.Uint32(b[8:])))
	bpp := int(le.Uint16(b[14:]))
	comp := le.Uint32(b[16:])
	used := int(le.Uint32(b[32:]))
	if hsize < 40 || hsize > len(b) || w <= 0 || h == 0 {
		return nil, errNotImage
	}
	topDown := h < 0
	if topDown {
		h = -h
	}
	if w*h > maxPixels {
		return nil, errTooLarge
	}
	const biRGB, biBitfields = 0, 3
	off := hsize
	masks := [3]uint32{0xff0000, 0xff00, 0xff} // R, G, B for BI_RGB
	if comp == biBitfields {
		if hsize == 40 { // masks follow a plain BITMAPINFOHEADER
			if len(b) < 52 {
				return nil, errNotImage
			}
			off += 12
		}
		masks = [3]uint32{le.Uint32(b[40:]), le.Uint32(b[44:]), le.Uint32(b[48:])}
	}
	if bpp <= 8 && used == 0 {
		used = 1 << bpp
	}
	off += used * 4
	if (bpp != 24 && bpp != 32) || (comp != biRGB && comp != biBitfields) || (bpp == 24 && comp != biRGB) {
		return decodeOtherDIB(b, off)
	}
	stride := (w*bpp + 31) / 32 * 4
	if off+stride*h > len(b) {
		return nil, errNotImage
	}
	img := image.NewRGBA(image.Rect(0, 0, w, h))
	for y := 0; y < h; y++ {
		sy := h - 1 - y
		if topDown {
			sy = y
		}
		row := b[off+sy*stride:]
		for x := 0; x < w; x++ {
			var c color.RGBA
			if bpp == 24 {
				p := row[x*3:]
				c = color.RGBA{R: p[2], G: p[1], B: p[0], A: 255}
			} else {
				v := le.Uint32(row[x*4:])
				c = color.RGBA{R: channel(v, masks[0]), G: channel(v, masks[1]), B: channel(v, masks[2]), A: 255}
			}
			img.SetRGBA(x, y, c)
		}
	}
	return img, nil
}

// channel extracts one colour channel given its bit mask and scales it to 8 bits.
func channel(v, mask uint32) uint8 {
	if mask == 0 {
		return 0
	}
	shift := bits.TrailingZeros32(mask)
	n := bits.OnesCount32(mask)
	x := (v & mask) >> shift
	if n >= 8 {
		return uint8(x >> (n - 8))
	}
	return uint8(x * 255 / (1<<n - 1))
}

// decodeOtherDIB prefixes a BITMAPFILEHEADER and lets x/image/bmp read the rest.
func decodeOtherDIB(b []byte, pixOff int) (image.Image, error) {
	var hdr [14]byte
	hdr[0], hdr[1] = 'B', 'M'
	binary.LittleEndian.PutUint32(hdr[2:], uint32(14+len(b)))
	binary.LittleEndian.PutUint32(hdr[10:], uint32(14+pixOff))
	img, err := bmp.Decode(bytes.NewReader(append(hdr[:], b...)))
	if err != nil {
		return nil, errors.New("The clipboard picture is in a format this app cannot read. Save it as PNG and drop the file.")
	}
	return img, nil
}
