//go:build !windows && !linux && (!darwin || ios)

package main

import (
	"errors"
	"image"

	"gioui.org/app"
)

// otherNative covers the systems with no native code yet (BSDs, iOS, Android): no file drop and
// no clipboard pictures; text paste and "choose a file" still work through Gio.
type otherNative struct{}

func newNative() native { return otherNative{} }

func (otherNative) attach(*app.Window, app.ViewEvent, func([]string)) error {
	return errors.New("file drop is not supported on this system yet")
}

func (otherNative) clipImage() (image.Image, error) { return nil, nil }
