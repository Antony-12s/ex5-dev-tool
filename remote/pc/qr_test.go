package main

import (
	"bytes"
	"image"
	"image/color"
	"image/png"
	"testing"

	"github.com/makiuchi-d/gozxing"
	"github.com/makiuchi-d/gozxing/qrcode"
)

// qrPNG renders text as a QR code PNG, like the screenshot of the car's Pair PC page.
func qrPNG(t *testing.T, text string) []byte {
	t.Helper()
	m, err := qrcode.NewQRCodeWriter().Encode(text, gozxing.BarcodeFormat_QR_CODE, 300, 300, nil)
	if err != nil {
		t.Fatal(err)
	}
	img := image.NewGray(image.Rect(0, 0, m.GetWidth(), m.GetHeight()))
	for y := 0; y < m.GetHeight(); y++ {
		for x := 0; x < m.GetWidth(); x++ {
			c := color.Gray{Y: 255}
			if m.Get(x, y) {
				c = color.Gray{Y: 0}
			}
			img.SetGray(x, y, c)
		}
	}
	var buf bytes.Buffer
	if err := png.Encode(&buf, img); err != nil {
		t.Fatal(err)
	}
	return buf.Bytes()
}

func TestQRFromPNGBytes(t *testing.T) {
	img, err := decodeImage(qrPNG(t, "tcEXAMPLEADDRESS"))
	if err != nil {
		t.Fatal(err)
	}
	got, err := decodeQR(img)
	if err != nil || got != "tcEXAMPLEADDRESS" {
		t.Fatal(got, err)
	}
}

func TestDecodeImageRejectsNonImage(t *testing.T) {
	if _, err := decodeImage([]byte("hello, not an image")); err != errNotImage {
		t.Fatal("text accepted as image", err)
	}
	if _, err := decodeImage(make([]byte, maxImageBytes+1)); err != errTooLarge {
		t.Fatal("oversized file accepted", err)
	}
}

func TestDecodeImageRejectsHugePicture(t *testing.T) {
	// A tiny file that claims 8000x8000 pixels must be refused before it is decoded.
	var buf bytes.Buffer
	if err := png.Encode(&buf, image.NewGray(image.Rect(0, 0, 8000, 8000))); err != nil {
		t.Fatal(err)
	}
	if _, err := decodeImage(buf.Bytes()); err != errTooLarge {
		t.Fatal(err)
	}
}

func TestQRBlankImageHasNoCode(t *testing.T) {
	blank := image.NewGray(image.Rect(0, 0, 200, 200))
	for i := range blank.Pix {
		blank.Pix[i] = 255
	}
	if _, err := decodeQR(blank); err == nil {
		t.Fatal("blank image decoded")
	}
}

func TestValidAddress(t *testing.T) {
	for addr, want := range map[string]bool{
		"tcEXAMPLEADDRESS": true,
		"tc":               false,
		"T7GA-PF4R":        false,
		"tc with space":    false,
		"":                 false,
	} {
		if validAddress(addr) != want {
			t.Fatalf("%q: want %v", addr, want)
		}
	}
}
