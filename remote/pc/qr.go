package main

// qr.go — QR code decoding and Windows clipboard helpers for the pair command.
// All public-ish functions in this file are small and testable.

import (
	"errors"
	"fmt"
	"image"
	_ "image/gif"
	_ "image/jpeg"
	_ "image/png"
	"os"
	"os/exec"
	"path/filepath"
	"strings"

	"github.com/makiuchi-d/gozxing"
	"github.com/makiuchi-d/gozxing/qrcode"
)

// decodeQR returns the text payload of the first QR code found in img.
// Returns an error when no QR code is detected.
func decodeQR(img image.Image) (string, error) {
	bmp, err := gozxing.NewBinaryBitmapFromImage(img)
	if err != nil {
		return "", fmt.Errorf("QR decode: %w", err)
	}
	result, err := qrcode.NewQRCodeReader().Decode(bmp, nil)
	if err != nil {
		return "", errors.New("no QR code found in image")
	}
	return result.GetText(), nil
}

// readQRFile opens a PNG/JPG/JPEG/GIF file and returns the QR payload it contains.
func readQRFile(path string) (string, error) {
	f, err := os.Open(path)
	if err != nil {
		return "", fmt.Errorf("cannot open image: %w", err)
	}
	defer f.Close()
	img, _, err := image.Decode(f)
	if err != nil {
		return "", fmt.Errorf("cannot decode image file: %w", err)
	}
	return decodeQR(img)
}

// clipReader is the injectable Windows-clipboard reader used by resolveFromClip.
// Override in tests to avoid PowerShell calls.
var clipReader = windowsClipReader

// windowsClipReader reads the Windows clipboard via PowerShell.
//
// Returns:
//   - (text, "", nil)     when the clipboard holds a text string (trimmed).
//   - ("", imgPath, nil)  when it holds a bitmap image; imgPath is a temp PNG
//     inside tempDir that the caller must delete when done.
//   - ("", "", err)       when the clipboard is empty or holds neither.
func windowsClipReader(tempDir string) (text string, imgPath string, err error) {
	// --- attempt 1: text ---
	out, e := exec.Command("powershell", "-NoProfile", "-Command",
		`[Console]::OutputEncoding = [System.Text.Encoding]::UTF8; `+
			`$t = Get-Clipboard -Raw; `+
			`if ($null -ne $t -and $t.Trim() -ne '') { Write-Output $t; exit 0 }; exit 1`,
	).Output()
	if e == nil {
		t := strings.TrimSpace(string(out))
		if t != "" {
			return t, "", nil
		}
	}

	// --- attempt 2: bitmap image ---
	tmpFile := filepath.Join(tempDir, "clip.png")
	ps := fmt.Sprintf(
		`Add-Type -AssemblyName System.Windows.Forms; `+
			`$img = [System.Windows.Forms.Clipboard]::GetImage(); `+
			`if ($null -ne $img) { `+
			`$img.Save('%s', [System.Drawing.Imaging.ImageFormat]::Png); exit 0 `+
			`}; exit 1`,
		filepath.ToSlash(tmpFile))
	if e := exec.Command("powershell", "-NoProfile", "-Command", ps).Run(); e == nil {
		return "", tmpFile, nil
	}

	return "", "", errors.New("clipboard is empty or contains neither text nor an image")
}
