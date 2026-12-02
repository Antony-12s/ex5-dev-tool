package main

import (
	"bytes"
	"errors"
	"fmt"
	"image"
	_ "image/gif"
	_ "image/jpeg"
	_ "image/png"

	"github.com/makiuchi-d/gozxing"
	"github.com/makiuchi-d/gozxing/qrcode"
	_ "golang.org/x/image/bmp"
	_ "golang.org/x/image/webp"
)

// maxImageBytes caps a dropped or pasted screenshot file before it is decoded.
const maxImageBytes = 8 << 20

// maxPixels caps the decoded size (a 4K screenshot is about 8.3 million pixels).
const maxPixels = 40 << 20

var (
	errNotImage = errors.New("That is not an image. Drop a screenshot of the QR code.")
	errTooLarge = errors.New("That image is too large. Crop it to the QR code.")
)

// decodeQR returns the payload of the first QR code in img.
func decodeQR(img image.Image) (string, error) {
	bmp, err := gozxing.NewBinaryBitmapFromImage(img)
	if err != nil {
		return "", fmt.Errorf("cannot read image: %w", err)
	}
	hints := map[gozxing.DecodeHintType]interface{}{gozxing.DecodeHintType_TRY_HARDER: true}
	res, err := qrcode.NewQRCodeReader().Decode(bmp, hints)
	if err != nil {
		return "", errors.New("No QR code found in that image. Crop closer to the code, or paste the address instead.")
	}
	return res.GetText(), nil
}

// decodeImage turns the bytes of an image file (PNG, JPEG, GIF, BMP, WebP) into an image.
func decodeImage(raw []byte) (image.Image, error) {
	if len(raw) > maxImageBytes {
		return nil, errTooLarge
	}
	cfg, _, err := image.DecodeConfig(bytes.NewReader(raw))
	if err != nil {
		return nil, errNotImage
	}
	if cfg.Width*cfg.Height > maxPixels {
		return nil, errTooLarge
	}
	img, _, err := image.Decode(bytes.NewReader(raw))
	if err != nil {
		return nil, errNotImage
	}
	return img, nil
}
