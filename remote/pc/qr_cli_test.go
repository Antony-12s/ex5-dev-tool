package main

// qr_test.go — tests for QR decoding, file input, and clipboard modes.
// Uses gozxing's own writer to generate test QR images so no external fixture files are needed.
// fakeAddr is a syntactically valid but non-secret fake tailcat address used only in tests.

import (
	"errors"
	"image"
	"image/color"
	"image/png"
	"os"
	"path/filepath"
	"strings"
	"testing"

	"github.com/makiuchi-d/gozxing"
	"github.com/makiuchi-d/gozxing/qrcode"
)

// fakeAddr starts with "tc" and is 42 characters long — passes pair() validation.
// It is not a real tailcat address.
const fakeAddr = "tcFAKE0001FAKE0002FAKE0003FAKE0004FAKE0005"

// makeQR generates a QR code BitMatrix for text at the given pixel size.
func makeQR(t *testing.T, text string, size int) *gozxing.BitMatrix {
	t.Helper()
	bm, err := qrcode.NewQRCodeWriter().Encode(text, gozxing.BarcodeFormat_QR_CODE, size, size, nil)
	if err != nil {
		t.Fatal("QR encode:", err)
	}
	return bm
}

// bitMatrixToGray converts a gozxing BitMatrix to a standard grayscale image.
func bitMatrixToGray(bm *gozxing.BitMatrix) *image.Gray {
	w, h := bm.GetWidth(), bm.GetHeight()
	img := image.NewGray(image.Rect(0, 0, w, h))
	for y := 0; y < h; y++ {
		for x := 0; x < w; x++ {
			if bm.Get(x, y) {
				img.SetGray(x, y, color.Gray{Y: 0}) // dark module
			} else {
				img.SetGray(x, y, color.Gray{Y: 255}) // light module
			}
		}
	}
	return img
}

// savePNG writes img to a new file at path.
func savePNG(t *testing.T, path string, img image.Image) {
	t.Helper()
	f, err := os.Create(path)
	if err != nil {
		t.Fatal(err)
	}
	defer f.Close()
	if err := png.Encode(f, img); err != nil {
		t.Fatal(err)
	}
}

// TestDecodeQR — basic round-trip: encode → decode → match.
func TestDecodeQR(t *testing.T) {
	img := bitMatrixToGray(makeQR(t, fakeAddr, 256))
	got, err := decodeQR(img)
	if err != nil {
		t.Fatal(err)
	}
	if got != fakeAddr {
		t.Fatalf("decoded %q, want %q", got, fakeAddr)
	}
}

// TestDecodeQR720 — 720x720 px, the size the car screen produces.
func TestDecodeQR720(t *testing.T) {
	img := bitMatrixToGray(makeQR(t, fakeAddr, 720))
	got, err := decodeQR(img)
	if err != nil {
		t.Fatal(err)
	}
	if got != fakeAddr {
		t.Fatalf("decoded %q, want %q", got, fakeAddr)
	}
}

// TestDecodeQREmbedded — QR (150 px) centred in a 400x400 white canvas,
// simulating a Win+Shift+S screenshot where the QR is not full-frame.
func TestDecodeQREmbedded(t *testing.T) {
	qrSize := 150
	canvasSize := 400
	offset := (canvasSize - qrSize) / 2 // 125

	qrImg := bitMatrixToGray(makeQR(t, fakeAddr, qrSize))

	canvas := image.NewNRGBA(image.Rect(0, 0, canvasSize, canvasSize))
	// White background
	for y := 0; y < canvasSize; y++ {
		for x := 0; x < canvasSize; x++ {
			canvas.SetNRGBA(x, y, color.NRGBA{R: 255, G: 255, B: 255, A: 255})
		}
	}
	// Copy QR into canvas
	for y := 0; y < qrSize; y++ {
		for x := 0; x < qrSize; x++ {
			canvas.Set(x+offset, y+offset, qrImg.At(x, y))
		}
	}

	got, err := decodeQR(canvas)
	if err != nil {
		t.Fatal("decodeQR on embedded QR:", err)
	}
	if got != fakeAddr {
		t.Fatalf("decoded %q, want %q", got, fakeAddr)
	}
}

// TestDecodeQRBlankImage — a blank white image must return an error.
func TestDecodeQRBlankImage(t *testing.T) {
	img := image.NewGray(image.Rect(0, 0, 200, 200))
	for y := 0; y < 200; y++ {
		for x := 0; x < 200; x++ {
			img.SetGray(x, y, color.Gray{Y: 255})
		}
	}
	_, err := decodeQR(img)
	if err == nil {
		t.Fatal("expected error for blank image, got nil")
	}
}

// TestReadQRFile — file-based decode round-trip.
func TestReadQRFile(t *testing.T) {
	path := filepath.Join(t.TempDir(), "qr.png")
	savePNG(t, path, bitMatrixToGray(makeQR(t, fakeAddr, 256)))

	got, err := readQRFile(path)
	if err != nil {
		t.Fatal(err)
	}
	if got != fakeAddr {
		t.Fatalf("got %q, want %q", got, fakeAddr)
	}
}

// TestNonTCPayloadRejected — a QR with a non-tc payload decodes fine but
// must not pass the pair() validation (starts with "tc" AND len > 10).
func TestNonTCPayloadRejected(t *testing.T) {
	payload := "https://example.com/notacar"
	img := bitMatrixToGray(makeQR(t, payload, 256))
	text, err := decodeQR(img)
	if err != nil {
		t.Fatal(err)
	}
	// Confirm pair() would reject it.
	if strings.HasPrefix(text, "tc") && len(text) > 10 {
		t.Fatalf("non-tc payload unexpectedly passed pair() validation")
	}
}

// TestResolveAddrText — raw address text passthrough.
func TestResolveAddrText(t *testing.T) {
	addr, code := resolveAddr(fakeAddr)
	if code != 0 {
		t.Fatalf("code=%d", code)
	}
	if addr != fakeAddr {
		t.Fatalf("addr mismatch: got %q", addr)
	}
}

// TestResolveAddrFile — existing PNG file is decoded as a QR.
func TestResolveAddrFile(t *testing.T) {
	path := filepath.Join(t.TempDir(), "qr.png")
	savePNG(t, path, bitMatrixToGray(makeQR(t, fakeAddr, 256)))

	addr, code := resolveAddr(path)
	if code != 0 {
		t.Fatalf("code=%d", code)
	}
	if addr != fakeAddr {
		t.Fatalf("addr=%q, want %q", addr, fakeAddr)
	}
}

// TestClipTextMode — mocked clipboard returns text; resolveFromClip should return it unchanged.
func TestClipTextMode(t *testing.T) {
	old := clipReader
	clipReader = func(_ string) (string, string, error) {
		return fakeAddr, "", nil
	}
	defer func() { clipReader = old }()

	addr, code := resolveFromClip()
	if code != 0 {
		t.Fatalf("resolveFromClip returned code %d", code)
	}
	if addr != fakeAddr {
		t.Fatalf("got %q, want %q", addr, fakeAddr)
	}
}

// TestClipImageMode — mocked clipboard returns a temp PNG containing a QR.
func TestClipImageMode(t *testing.T) {
	dir := t.TempDir()
	imgPath := filepath.Join(dir, "clip.png")
	savePNG(t, imgPath, bitMatrixToGray(makeQR(t, fakeAddr, 256)))

	old := clipReader
	clipReader = func(_ string) (string, string, error) {
		return "", imgPath, nil
	}
	defer func() { clipReader = old }()

	addr, code := resolveFromClip()
	if code != 0 {
		t.Fatalf("resolveFromClip returned code %d", code)
	}
	if addr != fakeAddr {
		t.Fatalf("got %q, want %q", addr, fakeAddr)
	}
}

// TestClipEmpty — mocked clipboard returns an error; resolveFromClip must fail.
func TestClipEmpty(t *testing.T) {
	old := clipReader
	clipReader = func(_ string) (string, string, error) {
		return "", "", errors.New("clipboard is empty or contains neither text nor an image")
	}
	defer func() { clipReader = old }()

	_, code := resolveFromClip()
	if code == 0 {
		t.Fatal("expected non-zero exit code for empty clipboard")
	}
}
