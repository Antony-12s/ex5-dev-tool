//go:build darwin && !ios

// UNTESTED: this file and native_darwin.m have never been compiled. They were written on a
// Windows machine without a macOS SDK or clang; build and try them on a Mac before relying on them.

package main

/*
#cgo CFLAGS: -x objective-c -fobjc-arc -Wno-deprecated-declarations
#cgo LDFLAGS: -framework AppKit
#include <stdint.h>
#include <stdlib.h>

int ex5ClipPNG(void **data, size_t *len);
void ex5DropAttach(uintptr_t view);
*/
import "C"

import (
	"image"
	"strings"
	"sync"
	"unsafe"

	"gioui.org/app"
)

type macNative struct{}

func newNative() native { return macNative{} }

var macDrop struct {
	sync.Mutex
	view uintptr
	fn   func([]string)
}

// attach registers the Gio NSView for file URL drags and adds draggingEntered: and
// performDragOperation: to its class (see native_darwin.m). AppKit calls must run on the main
// thread, which is where w.Run executes on macOS.
func (macNative) attach(w *app.Window, e app.ViewEvent, drop func([]string)) error {
	v, ok := e.(app.AppKitViewEvent)
	if !ok || !v.Valid() {
		return nil
	}
	macDrop.Lock()
	macDrop.fn = drop
	done := macDrop.view == v.View
	macDrop.view = v.View
	macDrop.Unlock()
	if !done {
		w.Run(func() { C.ex5DropAttach(C.uintptr_t(v.View)) })
	}
	return nil
}

//export ex5DropPaths
func ex5DropPaths(list *C.char) {
	paths := strings.Split(strings.TrimRight(C.GoString(list), "\n"), "\n")
	macDrop.Lock()
	fn := macDrop.fn
	macDrop.Unlock()
	if fn != nil && len(paths) > 0 && paths[0] != "" {
		go fn(paths) // do not block AppKit's drag session
	}
}

// clipImage reads PNG (or TIFF converted to PNG) from the general pasteboard.
func (macNative) clipImage() (image.Image, error) {
	var data unsafe.Pointer
	var n C.size_t
	if C.ex5ClipPNG(&data, &n) == 0 {
		return nil, nil
	}
	defer C.free(data)
	if int(n) > maxImageBytes {
		return nil, errTooLarge
	}
	return decodeImage(C.GoBytes(data, C.int(n)))
}
