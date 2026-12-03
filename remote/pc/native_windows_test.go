//go:build windows

package main

import (
	"os"
	"path/filepath"
	"runtime"
	"testing"
	"time"
	"unicode/utf16"
	"unsafe"

	"golang.org/x/sys/windows"
)

var (
	procGlobalAlloc      = kernel32.NewProc("GlobalAlloc")
	procGlobalFree       = kernel32.NewProc("GlobalFree")
	procCreateWindowExW  = user32.NewProc("CreateWindowExW")
	procDestroyWindow    = user32.NewProc("DestroyWindow")
	procSendMessageW     = user32.NewProc("SendMessageW")
	procEmptyClipboard   = user32.NewProc("EmptyClipboard")
	procSetClipboardData = user32.NewProc("SetClipboardData")
)

const gmemMoveable = 0x0002

// globalBytes copies b into a movable global memory block, as the shell and the clipboard use.
func globalBytes(t *testing.T, b []byte) uintptr {
	t.Helper()
	h, _, err := procGlobalAlloc.Call(gmemMoveable, uintptr(len(b)))
	if h == 0 {
		t.Fatal(err)
	}
	p, _, _ := procGlobalLock.Call(h)
	copy(unsafe.Slice((*byte)(ptr(p)), len(b)), b)
	procGlobalUnlock.Call(h)
	return h
}

// hdrop builds a DROPFILES block (what Explorer sends with WM_DROPFILES) listing paths.
func hdrop(t *testing.T, paths ...string) uintptr {
	var list []uint16
	for _, p := range paths {
		list = append(list, utf16.Encode([]rune(p))...)
		list = append(list, 0)
	}
	list = append(list, 0)
	b := make([]byte, 20+2*len(list))
	*(*uint32)(unsafe.Pointer(&b[0])) = 20 // pFiles: offset of the list
	*(*uint32)(unsafe.Pointer(&b[16])) = 1 // fWide
	for i, c := range list {
		b[20+2*i], b[21+2*i] = byte(c), byte(c>>8)
	}
	return globalBytes(t, b)
}

func TestDropPathsReadsHDROP(t *testing.T) {
	two := "D:\\caf\u00e9 \u00fc\\two.jpg" // non-ASCII names must survive UTF-16
	h := hdrop(t, `C:\shots\qr one.png`, two)
	defer procGlobalFree.Call(h)
	got := dropPaths(h)
	if len(got) != 2 || got[0] != `C:\shots\qr one.png` || got[1] != two {
		t.Fatal(got)
	}
}

// TestWindowDropReachesHandler subclasses a real window the way the app does with Gio's window,
// sends it WM_DROPFILES and checks that the drop callback gets the file and the file holds the QR.
func TestWindowDropReachesHandler(t *testing.T) {
	runtime.LockOSThread()
	defer runtime.UnlockOSThread()
	cls, _ := windows.UTF16PtrFromString("STATIC")
	hwnd, _, err := procCreateWindowExW.Call(0, uintptr(unsafe.Pointer(cls)), 0, 0, 0, 0, 10, 10, 0, 0, 0, 0)
	if hwnd == 0 {
		t.Fatal(err)
	}
	defer procDestroyWindow.Call(hwnd)
	t.Cleanup(func() {
		winHook.Lock()
		winHook.hwnd, winHook.oldProc, winHook.drop = 0, 0, nil
		winHook.Unlock()
	})
	got := make(chan []string, 1)
	if err := hookWindow(hwnd, func(p []string) { got <- p }); err != nil {
		t.Fatal(err)
	}
	// Other messages still reach the original window procedure.
	if r, _, _ := procSendMessageW.Call(hwnd, 0x000E /* WM_GETTEXTLENGTH */, 0, 0); r != 0 {
		t.Fatal("text length", r)
	}
	png := filepath.Join(t.TempDir(), "qr.png")
	if err := os.WriteFile(png, qrPNG(t, "tcEXAMPLEADDRESS"), 0o600); err != nil {
		t.Fatal(err)
	}
	procSendMessageW.Call(hwnd, wmDropFiles, hdrop(t, png), 0) // DragFinish frees the block
	select {
	case paths := <-got:
		img, err := firstImage(paths)
		if err != nil {
			t.Fatal(err)
		}
		if a, err := qrAddress(img); err != nil || a != "tcEXAMPLEADDRESS" {
			t.Fatal(a, err)
		}
	case <-time.After(5 * time.Second):
		t.Fatal("drop callback not called")
	}
}

// TestClipboardDIB puts a bitmap on the real clipboard and reads it back as the app does on
// Ctrl+V. It replaces the clipboard content, so it only runs with EX5_CLIPBOARD_TEST=1.
func TestClipboardDIB(t *testing.T) {
	if os.Getenv("EX5_CLIPBOARD_TEST") != "1" {
		t.Skip("set EX5_CLIPBOARD_TEST=1 to let this test replace the clipboard")
	}
	qr, err := decodeImage(qrPNG(t, "tcEXAMPLEADDRESS"))
	if err != nil {
		t.Fatal(err)
	}
	func() {
		runtime.LockOSThread()
		defer runtime.UnlockOSThread()
		if r, _, err := procOpenClipboard.Call(0); r == 0 {
			t.Fatal(err)
		}
		defer procCloseClipboard.Call()
		procEmptyClipboard.Call()
		h := globalBytes(t, makeDIB(qr, 32, 40, false, false))
		if r, _, err := procSetClipboardData.Call(cfDIB, h); r == 0 {
			t.Fatal(err)
		}
	}()
	img, err := winNative{}.clipImage()
	if err != nil || img == nil {
		t.Fatal(img, err)
	}
	if a, err := qrAddress(img); err != nil || a != "tcEXAMPLEADDRESS" {
		t.Fatal(a, err)
	}
}
