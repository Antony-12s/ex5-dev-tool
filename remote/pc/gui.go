package main

import (
	"context"
	_ "embed"
	"encoding/json"
	"errors"
	"fmt"
	"os"
	"sort"
	"strings"
	"sync"

	webview2 "github.com/jchv/go-webview2"
	"github.com/tailscale/tailcat"
)

//go:embed ui.html
var uiHTML string

// guiAdbAddr is the local adb listener the window uses (same default as the CLI).
const guiAdbAddr = "127.0.0.1:17555"

type carView struct {
	ID   string `json:"id"`
	Name string `json:"name"`
}

type pairResult struct {
	ID  string `json:"id"`
	Dup bool   `json:"dup"`
}

// gui holds the window and the state the page can change. pending is a tailcat address waiting for Pair;
// it is never sent to the page, only its public Device ID is.
type gui struct {
	wv      webview2.WebView
	mu      sync.Mutex
	pending string
	cancel  context.CancelFunc // non-nil while a session is starting or running
}

// runGUI opens the window. Bound functions run on the UI thread, so anything slow runs in a goroutine.
func runGUI() int {
	enableDPIAware()
	w := webview2.NewWithOptions(webview2.WebViewOptions{
		Debug: os.Getenv("EX5REMOTE_DEBUG") != "",
		WindowOptions: webview2.WindowOptions{
			Title: "EX5 Remote", Width: scaleToDPI(820), Height: scaleToDPI(540), Center: true,
		},
	})
	if w == nil {
		fmt.Fprintln(os.Stderr, "Cannot open the window. Install the Microsoft Edge WebView2 Runtime.")
		return 1
	}
	g := &gui{wv: w}
	binds := map[string]interface{}{
		"listCars":      g.listCars,
		"readQR":        g.readQR,
		"pairText":      g.pairText,
		"pairSave":      g.pairSave,
		"connectCar":    g.connectCar,
		"disconnectCar": g.disconnectCar,
		"renameCar":     g.renameCar,
		"deleteCar":     g.deleteCar,
	}
	for name, f := range binds {
		if err := w.Bind(name, f); err != nil {
			fmt.Fprintln(os.Stderr, "bind", name, err)
			return 1
		}
	}
	w.SetHtml(uiHTML)
	w.Run()
	g.disconnectCar()
	w.Destroy()
	return 0
}

func (g *gui) listCars() ([]carView, error) {
	path, err := configPath()
	if err != nil {
		return nil, err
	}
	m, err := loadDevices(path)
	if err != nil {
		return nil, err
	}
	out := []carView{}
	for key, dev := range m {
		if len(key) != 8 {
			continue
		}
		out = append(out, carView{ID: key[:4] + "-" + key[4:], Name: dev.Name})
	}
	sort.Slice(out, func(i, j int) bool { return out[i].ID < out[j].ID })
	return out, nil
}

// readQR decodes a dropped or pasted screenshot (data URL) and keeps the address it holds.
func (g *gui) readQR(dataURL string) (carView, error) {
	img, err := decodeDataURL(dataURL)
	if err != nil {
		g.setPending("")
		return carView{}, err
	}
	text, err := decodeQR(img)
	if err != nil {
		g.setPending("")
		return carView{}, err
	}
	return g.setPending(strings.TrimSpace(text))
}

// pairText takes an address typed or pasted by hand.
func (g *gui) pairText(addr string) (carView, error) {
	return g.setPending(strings.TrimSpace(addr))
}

// setPending keeps a valid address for pairSave and returns only its public ID.
func (g *gui) setPending(addr string) (carView, error) {
	g.mu.Lock()
	defer g.mu.Unlock()
	if !validAddress(addr) {
		g.pending = ""
		return carView{}, errors.New("That is not a car address. Use the QR code or the tailcat address from the car.")
	}
	g.pending = addr
	return carView{ID: deviceID(addr)}, nil
}

func (g *gui) pairSave() (pairResult, error) {
	g.mu.Lock()
	addr := g.pending
	g.pending = ""
	g.mu.Unlock()
	if addr == "" {
		return pairResult{}, errors.New("Nothing to pair yet")
	}
	path, err := configPath()
	if err != nil {
		return pairResult{}, err
	}
	m, err := loadDevices(path)
	if err != nil {
		return pairResult{}, err
	}
	id, dup, err := addDevice(path, addr, fmt.Sprintf("EX5 %d", len(m)+1))
	if err != nil {
		return pairResult{}, err
	}
	return pairResult{ID: id, Dup: dup}, nil
}

// connectCar validates synchronously, then opens the car gate in the background.
// Progress arrives as window.ex5Event({state, msg}): gate, adb, attached, error, ended.
func (g *gui) connectCar(rawID, code string) error {
	id := normalizeID(rawID)
	if id == "" {
		return errors.New("Invalid Device ID")
	}
	if len(code) != 6 || strings.Trim(code, "0123456789") != "" {
		return errors.New("The code must be 6 digits")
	}
	dev, err := lookupDevice(id)
	if err != nil {
		return err
	}
	ctx, cancel := context.WithCancel(context.Background())
	g.mu.Lock()
	if g.cancel != nil {
		g.mu.Unlock()
		cancel()
		return errors.New("Already connected. Disconnect first.")
	}
	g.cancel = cancel
	g.mu.Unlock()
	go g.run(ctx, cancel, tailcat.NewClient(tailcat.Addr(dev.Address)), code)
	return nil
}

func (g *gui) run(ctx context.Context, cancel context.CancelFunc, client dialer, code string) {
	defer cancel()
	s, err := startSession(ctx, client, code, guiAdbAddr)
	if err != nil {
		g.clearCancel()
		g.emit("error", err.Error())
		return
	}
	g.emit("gate", s.Target)
	err = s.serve(ctx, g.emit)
	g.clearCancel()
	msg := ""
	if err != nil && ctx.Err() == nil {
		msg = err.Error()
	}
	g.emit("ended", msg)
}

func (g *gui) disconnectCar() {
	g.mu.Lock()
	c := g.cancel
	g.mu.Unlock()
	if c != nil {
		c()
	}
}

func (g *gui) clearCancel() {
	g.mu.Lock()
	g.cancel = nil
	g.mu.Unlock()
}

// emit runs on any goroutine; Dispatch moves the page update onto the UI thread.
func (g *gui) emit(state, msg string) {
	b, _ := json.Marshal(map[string]string{"state": state, "msg": msg})
	g.wv.Dispatch(func() { g.wv.Eval("window.ex5Event(" + string(b) + ")") })
}
