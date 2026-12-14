package main

import (
	"context"
	"errors"
	"fmt"
	"image"
	"io"
	"net"
	"os"
	"sort"
	"strconv"
	"strings"
	"sync"

	"github.com/tailscale/tailcat"
)

type carView struct {
	ID   string // with the dash, e.g. T7GA-PF4R
	Name string
}

// controller is everything the window does that does not depend on the UI toolkit, so it can be
// tested without a window. pending is a tailcat address waiting for Pair: it stays in Go memory and
// is never drawn, only its public Device ID is.
type controller struct {
	path     string // devices.json
	settings string // settings.json; "" = the port is not saved (tests)
	listen   string // local adb listener
	dial     func(addr string) dialer

	mu      sync.Mutex
	pending string
	cancel  context.CancelFunc // non-nil while a session is starting or running

	view viewer // the scrcpy window; killed when the session ends
}

func newController() (*controller, error) {
	path, err := configPath()
	if err != nil {
		return nil, err
	}
	sp := settingsPath(path)
	return &controller{path: path, settings: sp, listen: adbAddr(loadSettings(sp).AdbPort), dial: tailcatDial}, nil
}

// adbPort is the port of the local adb listener (0 when tests listen on any port).
func (c *controller) adbPort() int {
	c.mu.Lock()
	defer c.mu.Unlock()
	_, p, _ := net.SplitHostPort(c.listen)
	n, _ := strconv.Atoi(p)
	return n
}

// setAdbPort validates and saves a new local port; refused while a session is open.
func (c *controller) setAdbPort(text string) (int, error) {
	port, err := parsePort(text)
	if err != nil {
		return 0, err
	}
	if c.busy() {
		return 0, errors.New("Disconnect before changing the port")
	}
	if c.settings != "" {
		s := loadSettings(c.settings)
		s.AdbPort = port
		if err := saveSettings(c.settings, s); err != nil {
			return 0, err
		}
	}
	c.mu.Lock()
	c.listen = adbAddr(port)
	c.mu.Unlock()
	return port, nil
}

func tailcatDial(addr string) dialer { return tcClient{tailcat.NewClient(tailcat.Addr(addr))} }

// tcClient is the tailcat client plus a liveness check: a disco ping needs a fresh pong from the
// car's tailcat each time (Client.Ping returns at once after its first success, so it cannot tell).
type tcClient struct{ *tailcat.Client }

func (c tcClient) alive(ctx context.Context) error {
	_, err := c.DiscoPing(ctx)
	return err
}

// cars lists the paired cars sorted by ID.
func (c *controller) cars() ([]carView, error) {
	m, err := loadDevices(c.path)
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

var errNotAddress = errors.New("That is not a car address. Use the QR code or the tailcat address from the car.")

// setPending keeps a valid address for pairSave and returns only its Device ID.
func (c *controller) setPending(addr string) (string, error) {
	addr = strings.TrimSpace(addr)
	c.mu.Lock()
	defer c.mu.Unlock()
	if !validAddress(addr) {
		c.pending = ""
		return "", errNotAddress
	}
	c.pending = addr
	return deviceID(addr), nil
}

func (c *controller) clearPending() {
	c.mu.Lock()
	c.pending = ""
	c.mu.Unlock()
}

// qrAddress reads the QR code in img and returns the car address it holds.
func qrAddress(img image.Image) (string, error) {
	text, err := decodeQR(img)
	if err != nil {
		return "", err
	}
	text = strings.TrimSpace(text)
	if !validAddress(text) {
		return "", errNotAddress
	}
	return text, nil
}

// readQR decodes a dropped, chosen or pasted screenshot and keeps the address it holds.
func (c *controller) readQR(img image.Image) (string, error) {
	addr, err := qrAddress(img)
	if err != nil {
		c.clearPending()
		return "", err
	}
	return c.setPending(addr)
}

// readImageFile loads a screenshot from disk, refusing files that are too big to be one.
func readImageFile(path string) (image.Image, error) {
	f, err := os.Open(path)
	if err != nil {
		return nil, errors.New("Cannot open that file.")
	}
	defer f.Close()
	return readImage(f)
}

func readImage(r io.Reader) (image.Image, error) {
	b, err := io.ReadAll(io.LimitReader(r, maxImageBytes+1))
	if err != nil {
		return nil, errors.New("Cannot read that file.")
	}
	return decodeImage(b)
}

// firstImage returns the first of the dropped files that is an image.
func firstImage(paths []string) (image.Image, error) {
	err := errNotImage
	for _, p := range paths {
		if st, e := os.Stat(p); e != nil || st.IsDir() {
			continue
		}
		img, e := readImageFile(p)
		if e == nil {
			return img, nil
		}
		err = e
	}
	return nil, err
}

// pairSave stores the pending address. A new car is named "EX5 N" with the first free N.
func (c *controller) pairSave() (id string, dup bool, err error) {
	c.mu.Lock()
	addr := c.pending
	c.pending = ""
	c.mu.Unlock()
	if addr == "" {
		return "", false, errors.New("Nothing to pair yet")
	}
	m, err := loadDevices(c.path)
	if err != nil {
		return "", false, err
	}
	return addDevice(c.path, addr, nextName(m))
}

func nextName(m map[string]device) string {
	used := map[string]bool{}
	for _, d := range m {
		used[d.Name] = true
	}
	for n := len(m) + 1; ; n++ {
		if name := fmt.Sprintf("EX5 %d", n); !used[name] {
			return name
		}
	}
}

func validCode(code string) bool {
	return len(code) == 6 && strings.Trim(code, "0123456789") == ""
}

// connect validates at once, then opens the car gate in the background. ev gets, on any goroutine:
// gate (target), adb (adb connect output), attached, error (message) and ended (message or "").
func (c *controller) connect(rawID, code string, ev func(state, msg string)) error {
	id := normalizeID(rawID)
	if id == "" {
		return errors.New("Invalid Device ID")
	}
	if !validCode(code) {
		return errors.New("The code must be 6 digits")
	}
	m, err := loadDevices(c.path)
	if err != nil {
		return err
	}
	dev, ok := m[id]
	if !ok {
		return errors.New("Unknown ID; pair the car first")
	}
	ctx, cancel := context.WithCancel(context.Background())
	c.mu.Lock()
	if c.cancel != nil {
		c.mu.Unlock()
		cancel()
		return errors.New("Already connected. Disconnect first.")
	}
	listen := c.listen
	if err := checkPortFree(listen); err != nil {
		c.mu.Unlock()
		cancel()
		return err
	}
	c.cancel = cancel
	c.mu.Unlock()
	go c.run(ctx, cancel, c.dial(dev.Address), code, listen, ev)
	return nil
}

func (c *controller) run(ctx context.Context, cancel context.CancelFunc, d dialer, code, listen string, ev func(state, msg string)) {
	defer cancel()
	defer c.view.stop() // a dead tunnel must not leave a frozen scrcpy window
	s, err := startSession(ctx, d, code, listen)
	if err != nil {
		c.clearCancel()
		if ctx.Err() != nil {
			ev("ended", "") // Disconnect was pressed while connecting
			return
		}
		ev("error", err.Error())
		return
	}
	ev("gate", s.Target)
	err = s.serve(ctx, ev)
	c.clearCancel()
	msg := ""
	if err != nil && ctx.Err() == nil {
		msg = err.Error()
	}
	ev("ended", msg)
}

func (c *controller) disconnect() {
	c.mu.Lock()
	cancel := c.cancel
	c.mu.Unlock()
	if cancel != nil {
		cancel()
	}
}

// openViewer starts scrcpy on the session's adb target, titled after the car. It returns false
// when the viewer is already open. onExit gets scrcpy's error when it fails by itself.
func (c *controller) openViewer(car string, onExit func(msg string)) (bool, error) {
	if !c.busy() {
		return false, errors.New("Connect to the car first")
	}
	bin, err := findScrcpy()
	if err != nil {
		return false, err
	}
	var env []string
	if p, ok := adbBin(); ok {
		env = append(env, "ADB="+p) // same adb, same server as the session
	}
	return c.view.start(bin, scrcpyArgs(c.listen, car, viewOnly), env, onExit)
}

func (c *controller) busy() bool {
	c.mu.Lock()
	defer c.mu.Unlock()
	return c.cancel != nil
}

func (c *controller) clearCancel() {
	c.mu.Lock()
	c.cancel = nil
	c.mu.Unlock()
}

// rename and remove take the ID as shown in the window (with the dash).
func (c *controller) rename(id, name string) error {
	key := normalizeID(id)
	if key == "" {
		return errors.New("Invalid Device ID")
	}
	return renameDevice(c.path, key, name)
}

// remove refuses while a session is open, so a car in use is never forgotten under the connection.
func (c *controller) remove(id string) error {
	key := normalizeID(id)
	if key == "" {
		return errors.New("Invalid Device ID")
	}
	if c.busy() {
		return errors.New("Disconnect before deleting a car")
	}
	return removeDevice(c.path, key)
}
