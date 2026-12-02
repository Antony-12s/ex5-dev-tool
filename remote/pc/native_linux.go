//go:build linux

package main

import (
	"context"
	"errors"
	"image"
	"os"
	"os/exec"
	"time"

	"gioui.org/app"
)

type linuxNative struct{}

func newNative() native { return linuxNative{} }

// attach: file drop is not supported on Linux yet.
// TODO(linux drop): Gio's Wayland and X11 backends do not expose drag and drop (no wl_data_device
// offer for text/uri-list, no XDND handling) and give no handle we could hook from outside, unlike
// app.Win32ViewEvent on Windows. Supporting it needs a change inside gioui.org/app. Until then the
// Pair dialog offers Ctrl+V and "choose a file" instead.
func (linuxNative) attach(*app.Window, app.ViewEvent, func([]string)) error {
	return errors.New("file drop is not supported on Linux yet")
}

// clipImage asks wl-paste (Wayland) or xclip (X11) for a PNG on the clipboard. Neither tool
// exits 0 when the clipboard holds no PNG, which is reported as "no picture".
func (linuxNative) clipImage() (image.Image, error) {
	var tools [][]string
	if os.Getenv("WAYLAND_DISPLAY") != "" {
		tools = append(tools, []string{"wl-paste", "--no-newline", "--type", "image/png"})
	}
	if os.Getenv("DISPLAY") != "" {
		tools = append(tools, []string{"xclip", "-selection", "clipboard", "-t", "image/png", "-o"})
	}
	for _, t := range tools {
		p, err := exec.LookPath(t[0])
		if err != nil {
			continue
		}
		ctx, cancel := context.WithTimeout(context.Background(), 3*time.Second)
		out, err := exec.CommandContext(ctx, p, t[1:]...).Output()
		cancel()
		if err != nil || len(out) == 0 {
			continue
		}
		return decodeImage(out)
	}
	return nil, nil
}
