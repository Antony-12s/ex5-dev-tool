package main

import (
	"image"

	"gioui.org/app"
)

// native connects the window to the OS features Gio does not cover: files dropped on the window
// and pictures on the clipboard. Each OS has its own file: native_windows.go (tested),
// native_linux.go (clipboard only) and native_darwin.go/.m (untested).
type native interface {
	// attach runs for every app.ViewEvent. drop gets the paths of files dropped on the window and
	// may be called on any goroutine. An error means drops are not supported on this OS.
	attach(w *app.Window, e app.ViewEvent, drop func(paths []string)) error
	// clipImage returns the picture on the clipboard, or nil (and no error) when there is none.
	clipImage() (image.Image, error)
}
