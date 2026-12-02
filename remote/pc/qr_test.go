package main

import (
	"bytes"
	"encoding/base64"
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

func TestQRFromDataURL(t *testing.T) {
	url := "data:image/png;base64," + base64.StdEncoding.EncodeToString(qrPNG(t, "tcEXAMPLEADDRESS"))
	img, err := decodeDataURL(url)
	if err != nil {
		t.Fatal(err)
	}
	got, err := decodeQR(img)
	if err != nil || got != "tcEXAMPLEADDRESS" {
		t.Fatal(got, err)
	}
}

func TestDataURLRejectsNonImage(t *testing.T) {
	if _, err := decodeDataURL("data:text/plain;base64,aGk="); err == nil {
		t.Fatal("text accepted as image")
	}
	if _, err := decodeDataURL("not a data url"); err == nil {
		t.Fatal("garbage accepted")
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
