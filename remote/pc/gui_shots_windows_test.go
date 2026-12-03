//go:build windows

package main

import (
	"image"
	"image/png"
	"os"
	"path/filepath"
	"sync"

	"gioui.org/gpu/headless"
)

// With EX5_SHOTS=<folder>, the UI tests render chosen frames (mid-animation states included) to
// PNG through Gio's headless GPU renderer (Direct3D 11 here).
var shots struct {
	once sync.Once
	win  *headless.Window
	err  error
}

func init() {
	dir := os.Getenv("EX5_SHOTS")
	if dir == "" {
		return
	}
	shot = func(h *harness, name string) {
		shots.once.Do(func() { shots.win, shots.err = headless.NewWindow(1025, 675) })
		if shots.err != nil {
			h.t.Fatal("headless renderer:", shots.err)
		}
		if err := shots.win.Frame(&h.ops); err != nil {
			h.t.Fatal(err)
		}
		img := image.NewRGBA(image.Rect(0, 0, 1025, 675))
		if err := shots.win.Screenshot(img); err != nil {
			h.t.Fatal(err)
		}
		f, err := os.Create(filepath.Join(dir, name+".png"))
		if err != nil {
			h.t.Fatal(err)
		}
		defer f.Close()
		if err := png.Encode(f, img); err != nil {
			h.t.Fatal(err)
		}
	}
}
