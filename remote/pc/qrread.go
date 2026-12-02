package main

import (
	"bytes"
	"encoding/base64"
	"errors"
	"fmt"
	"image"
	_ "image/gif"
	_ "image/jpeg"
	_ "image/png"
	"strings"

	"github.com/makiuchi-d/gozxing"
	"github.com/makiuchi-d/gozxing/qrcode"
)

// maxImageBytes caps a dropped or pasted screenshot before it is decoded.
const maxImageBytes = 8 << 20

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

// decodeDataURL turns a "data:image/...;base64,..." string (what the page sends) into an image.
func decodeDataURL(s string) (image.Image, error) {
	const head = "data:image/"
	comma := strings.IndexByte(s, ',')
	if !strings.HasPrefix(s, head) || comma < 0 {
		return nil, errors.New("That is not an image. Drop a screenshot of the QR code.")
	}
	if len(s)-comma-1 > maxImageBytes*4/3+4 {
		return nil, errors.New("That image is too large. Crop it to the QR code.")
	}
	raw, err := base64.StdEncoding.DecodeString(s[comma+1:])
	if err != nil {
		return nil, errors.New("That is not an image. Drop a screenshot of the QR code.")
	}
	img, _, err := image.Decode(bytes.NewReader(raw))
	if err != nil {
		return nil, errors.New("That is not an image. Drop a screenshot of the QR code.")
	}
	return img, nil
}
