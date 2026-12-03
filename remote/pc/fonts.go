package main

import (
	"os"
	"path/filepath"
	"runtime"

	"gioui.org/font"
	"gioui.org/font/gofont"
	"gioui.org/font/opentype"
	"gioui.org/text"
)

// The window uses two typefaces: "ui" (Segoe UI on Windows) and "mono" (Consolas Bold, for the
// Device ID and code boxes). The files come from the OS; the Go fonts built into Gio are the
// fallback on any system where they are missing.
var (
	fontUI   = font.Font{Typeface: "ui, Go"}
	fontSemi = font.Font{Typeface: "ui, Go", Weight: font.SemiBold}
	fontMono = font.Font{Typeface: "mono, Go Mono", Weight: font.Bold}
)

type fontFile struct {
	typeface string
	weight   font.Weight
	paths    []string // first file that exists wins
}

func systemFonts() []fontFile {
	switch runtime.GOOS {
	case "windows":
		dir := filepath.Join(os.Getenv("WINDIR"), "Fonts")
		if os.Getenv("WINDIR") == "" {
			dir = `C:\Windows\Fonts`
		}
		f := func(n string) string { return filepath.Join(dir, n) }
		return []fontFile{
			{"ui", font.Normal, []string{f("segoeui.ttf")}},
			{"ui", font.SemiBold, []string{f("seguisb.ttf"), f("segoeuib.ttf")}},
			{"mono", font.Bold, []string{f("consolab.ttf"), f("courbd.ttf")}},
		}
	case "darwin":
		return []fontFile{
			{"ui", font.Normal, []string{"/System/Library/Fonts/Helvetica.ttc"}},
			{"ui", font.SemiBold, []string{"/System/Library/Fonts/Helvetica.ttc"}},
			{"mono", font.Bold, []string{"/System/Library/Fonts/Menlo.ttc"}},
		}
	default:
		d := []string{"/usr/share/fonts/truetype/dejavu/", "/usr/share/fonts/TTF/", "/usr/share/fonts/dejavu/"}
		in := func(n string) []string {
			var out []string
			for _, p := range d {
				out = append(out, p+n)
			}
			return out
		}
		return []fontFile{
			{"ui", font.Normal, in("DejaVuSans.ttf")},
			{"ui", font.SemiBold, in("DejaVuSans-Bold.ttf")},
			{"mono", font.Bold, in("DejaVuSansMono-Bold.ttf")},
		}
	}
}

// newShaper loads the system fonts once. It skips Gio's system font scan, which is slow on first start.
func newShaper() *text.Shaper {
	coll := append([]font.FontFace(nil), gofont.Collection()...)
	for _, ff := range systemFonts() {
		if face, ok := loadFace(ff); ok {
			coll = append(coll, face)
		}
	}
	return text.NewShaper(text.NoSystemFonts(), text.WithCollection(coll))
}

// loadFace reads the first existing file and picks the face closest to the wanted weight
// (a .ttc holds several).
func loadFace(ff fontFile) (font.FontFace, bool) {
	for _, p := range ff.paths {
		b, err := os.ReadFile(p)
		if err != nil {
			continue
		}
		faces, err := opentype.ParseCollection(b)
		if err != nil || len(faces) == 0 {
			continue
		}
		best := faces[0]
		for _, f := range faces {
			if f.Font.Style == font.Regular && dist(f.Font.Weight, ff.weight) < dist(best.Font.Weight, ff.weight) {
				best = f
			}
		}
		best.Font = font.Font{Typeface: font.Typeface(ff.typeface), Weight: ff.weight}
		return best, true
	}
	return font.FontFace{}, false
}

func dist(a, b font.Weight) int {
	if a > b {
		return int(a - b)
	}
	return int(b - a)
}
