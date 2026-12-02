//go:build windows

package main

import (
	"errors"
	"image"
	"runtime"
	"sync"
	"syscall"
	"time"
	"unicode/utf16"
	"unsafe"

	"gioui.org/app"
	"golang.org/x/sys/windows"
)

var (
	user32   = windows.NewLazySystemDLL("user32.dll")
	shell32  = windows.NewLazySystemDLL("shell32.dll")
	kernel32 = windows.NewLazySystemDLL("kernel32.dll")
	dwmapi   = windows.NewLazySystemDLL("dwmapi.dll")

	procDragAcceptFiles       = shell32.NewProc("DragAcceptFiles")
	procDragQueryFileW        = shell32.NewProc("DragQueryFileW")
	procDragFinish            = shell32.NewProc("DragFinish")
	procSetWindowLongPtrW     = user32.NewProc("SetWindowLongPtrW")
	procSetWindowLongW        = user32.NewProc("SetWindowLongW")
	procCallWindowProcW       = user32.NewProc("CallWindowProcW")
	procChangeMsgFilterEx     = user32.NewProc("ChangeWindowMessageFilterEx")
	procOpenClipboard         = user32.NewProc("OpenClipboard")
	procCloseClipboard        = user32.NewProc("CloseClipboard")
	procGetClipboardData      = user32.NewProc("GetClipboardData")
	procIsFormatAvailable     = user32.NewProc("IsClipboardFormatAvailable")
	procRegisterClipboardFmtW = user32.NewProc("RegisterClipboardFormatW")
	procGlobalLock            = kernel32.NewProc("GlobalLock")
	procGlobalUnlock          = kernel32.NewProc("GlobalUnlock")
	procGlobalSize            = kernel32.NewProc("GlobalSize")
	procDwmSetWindowAttribute = dwmapi.NewProc("DwmSetWindowAttribute")
)

const (
	wmDropFiles       = 0x0233
	wmCopyData        = 0x004A
	wmCopyGlobalData  = 0x0049
	wmNCDestroy       = 0x0082
	gwlpWndProc       = ^uintptr(3) // -4
	cfDIB             = 8
	cfHDROP           = 15
	cfDIBV5           = 17
	msgfltAllow       = 1
	dwmaDarkMode      = 20
	dwmaCaptionColor  = 35
	captionColorBGR   = 0x00202020 // #202020, the window background
	clipOpenAttempts  = 10
	clipOpenRetryWait = 15 * time.Millisecond
)

// winHook is the subclassed Gio window. Gio owns the window procedure; ours only takes
// WM_DROPFILES and hands every other message back to Gio through CallWindowProcW.
var winHook struct {
	sync.Mutex
	hwnd    uintptr
	oldProc uintptr
	drop    func([]string)
}

// wndProcCallback is created once: syscall.NewCallback slots are never freed.
var wndProcCallback = syscall.NewCallback(subclassProc)

func subclassProc(hwnd, msg, wParam, lParam uintptr) uintptr {
	winHook.Lock()
	old, drop := winHook.oldProc, winHook.drop
	if msg == wmNCDestroy {
		winHook.hwnd, winHook.oldProc = 0, 0
	}
	winHook.Unlock()
	if msg == wmDropFiles {
		paths := dropPaths(wParam)
		procDragFinish.Call(wParam)
		if drop != nil && len(paths) > 0 {
			go drop(paths) // never block the window thread
		}
		return 0
	}
	r, _, _ := procCallWindowProcW.Call(old, hwnd, msg, wParam, lParam)
	return r
}

// dropPaths lists the files in an HDROP (from WM_DROPFILES or CF_HDROP on the clipboard).
func dropPaths(hdrop uintptr) []string {
	n, _, _ := procDragQueryFileW.Call(hdrop, 0xFFFFFFFF, 0, 0)
	var out []string
	for i := uintptr(0); i < n; i++ {
		size, _, _ := procDragQueryFileW.Call(hdrop, i, 0, 0)
		if size == 0 {
			continue
		}
		buf := make([]uint16, size+1)
		procDragQueryFileW.Call(hdrop, i, uintptr(unsafe.Pointer(&buf[0])), size+1)
		out = append(out, string(utf16.Decode(buf[:size])))
	}
	return out
}

type winNative struct{}

func newNative() native { return winNative{} }

func (winNative) attach(w *app.Window, e app.ViewEvent, drop func([]string)) error {
	v, ok := e.(app.Win32ViewEvent)
	if !ok || !v.Valid() {
		return nil
	}
	// SetWindowLongPtrW and DragAcceptFiles touch the window, so run them on Gio's window thread.
	var err error
	w.Run(func() { err = hookWindow(v.HWND, drop) })
	return err
}

// hookWindow never holds winHook's lock across a system call: DragAcceptFiles and the DWM calls
// send messages to the window synchronously, which re-enter subclassProc on this thread.
func hookWindow(hwnd uintptr, drop func([]string)) error {
	winHook.Lock()
	winHook.drop = drop
	done := winHook.hwnd == hwnd
	winHook.Unlock()
	if done {
		return nil
	}
	// Dark title bar in the window's own colour (Windows 11; ignored by older versions).
	dark, caption := uint32(1), uint32(captionColorBGR)
	if procDwmSetWindowAttribute.Find() == nil {
		procDwmSetWindowAttribute.Call(hwnd, dwmaDarkMode, uintptr(unsafe.Pointer(&dark)), 4)
		procDwmSetWindowAttribute.Call(hwnd, dwmaCaptionColor, uintptr(unsafe.Pointer(&caption)), 4)
	}
	// Let drops in even if the app runs elevated (UIPI would block them otherwise).
	if procChangeMsgFilterEx.Find() == nil {
		for _, m := range []uintptr{wmDropFiles, wmCopyData, wmCopyGlobalData} {
			procChangeMsgFilterEx.Call(hwnd, m, msgfltAllow, 0)
		}
	}
	set := procSetWindowLongPtrW
	if set.Find() != nil {
		set = procSetWindowLongW // 32-bit Windows has no ...Ptr export
	}
	// SetWindowLongPtrW(GWLP_WNDPROC) sends no message, so nothing reaches subclassProc before
	// oldProc is stored below.
	old, _, callErr := set.Call(hwnd, gwlpWndProc, wndProcCallback)
	if old == 0 {
		return callErr
	}
	winHook.Lock()
	winHook.hwnd, winHook.oldProc = hwnd, old
	winHook.Unlock()
	procDragAcceptFiles.Call(hwnd, 1)
	return nil
}

// clipImage reads, in order: a "PNG" clipboard entry (browsers, Snipping Tool), a CF_DIB or
// CF_DIBV5 bitmap (Print Screen, most apps), or the first image file copied in Explorer.
func (winNative) clipImage() (image.Image, error) {
	// The clipboard is locked per thread: Open and Close must run on the same OS thread.
	runtime.LockOSThread()
	defer runtime.UnlockOSThread()
	opened := false
	for i := 0; i < clipOpenAttempts && !opened; i++ {
		if r, _, _ := procOpenClipboard.Call(0); r != 0 {
			opened = true
		} else {
			time.Sleep(clipOpenRetryWait) // another app holds it for a moment
		}
	}
	if !opened {
		return nil, errors.New("The clipboard is busy. Try Ctrl+V again.")
	}
	defer procCloseClipboard.Call()

	if f := pngFormat(); f != 0 && available(f) {
		if b, ok := clipBytes(f, maxImageBytes); ok {
			if img, err := decodeImage(b); err == nil {
				return img, nil
			}
		}
	}
	for _, f := range []uintptr{cfDIB, cfDIBV5} {
		if !available(f) {
			continue
		}
		b, ok := clipBytes(f, maxDIBBytes)
		if !ok {
			return nil, errTooLarge
		}
		return decodeDIB(b)
	}
	if available(cfHDROP) {
		if h, _, _ := procGetClipboardData.Call(cfHDROP); h != 0 {
			if paths := dropPaths(h); len(paths) > 0 {
				return firstImage(paths)
			}
		}
	}
	return nil, nil
}

func pngFormat() uintptr {
	name, _ := windows.UTF16PtrFromString("PNG")
	f, _, _ := procRegisterClipboardFmtW.Call(uintptr(unsafe.Pointer(name)))
	return f
}

func available(format uintptr) bool {
	r, _, _ := procIsFormatAvailable.Call(format)
	return r != 0
}

// clipBytes copies one clipboard entry. ok is false when it is missing or bigger than limit.
func clipBytes(format uintptr, limit int) ([]byte, bool) {
	h, _, _ := procGetClipboardData.Call(format)
	if h == 0 {
		return nil, false
	}
	size, _, _ := procGlobalSize.Call(h)
	if size == 0 || size > uintptr(limit) {
		return nil, false
	}
	p, _, _ := procGlobalLock.Call(h)
	if p == 0 {
		return nil, false
	}
	defer procGlobalUnlock.Call(h)
	src := unsafe.Slice((*byte)(ptr(p)), size)
	return append([]byte(nil), src...), true
}

// ptr turns a pointer returned by a system call into an unsafe.Pointer without tripping vet.
func ptr(p uintptr) unsafe.Pointer { return *(*unsafe.Pointer)(unsafe.Pointer(&p)) }
