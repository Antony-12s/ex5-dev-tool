package main

import "syscall"

// enableDPIAware tells Windows this process draws at the real screen resolution. Without it, Windows
// bitmap-stretches the window on scaled displays (125% here), which makes text look soft.
// Must run before the first window is created. Older Windows without the call are left as they are.
func enableDPIAware() {
	user32 := syscall.NewLazyDLL("user32.dll")
	if p := user32.NewProc("SetProcessDpiAwarenessContext"); p.Find() == nil {
		// DPI_AWARENESS_CONTEXT_PER_MONITOR_AWARE_V2 is -4.
		if r, _, _ := p.Call(^uintptr(3)); r != 0 {
			return
		}
	}
	shcore := syscall.NewLazyDLL("shcore.dll")
	if p := shcore.NewProc("SetProcessDpiAwareness"); p.Find() == nil {
		// PROCESS_PER_MONITOR_DPI_AWARE is 2.
		p.Call(2)
	}
}

// systemDPI returns the system DPI (96 = 100% scaling). Window sizes are in physical pixels once the
// process is DPI-aware, so they must be multiplied by this to keep the designed size.
func systemDPI() uint {
	p := syscall.NewLazyDLL("user32.dll").NewProc("GetDpiForSystem")
	if p.Find() != nil {
		return 96
	}
	d, _, _ := p.Call()
	if d == 0 {
		return 96
	}
	return uint(d)
}

// scaleToDPI converts a size designed at 100% scaling to physical pixels.
func scaleToDPI(v uint) uint { return v * systemDPI() / 96 }
