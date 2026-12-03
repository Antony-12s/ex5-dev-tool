package main

import (
	"context"
	"crypto/sha256"
	"encoding/base32"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"net"
	"os"
	"path/filepath"
	"regexp"
	"strings"
	"time"
)

const gatePort = 47001

// addressRE matches a tailcat address: "tc" + base64url (RawURLEncoding), no padding.
var addressRE = regexp.MustCompile(`^tc[A-Za-z0-9_-]{8,}$`)

type dialer interface {
	DialTCPPort(ctx context.Context, port uint16) (net.Conn, error)
}

type device struct {
	Address string `json:"address"`
	Name    string `json:"name,omitempty"`
}

func validAddress(s string) bool { return addressRE.MatchString(s) }

// deviceID is the public, non-secret handle of a car: base32(SHA-256(address))[:8] with a dash after 4.
func deviceID(addr string) string {
	h := sha256.Sum256([]byte(addr))
	s := base32.StdEncoding.WithPadding(base32.NoPadding).EncodeToString(h[:])[:8]
	return s[:4] + "-" + s[4:]
}

// normalizeID returns "" when the ID is invalid.
func normalizeID(s string) string {
	s = strings.ToUpper(strings.ReplaceAll(strings.ReplaceAll(strings.TrimSpace(s), " ", ""), "-", ""))
	if len(s) != 8 {
		return ""
	}
	for _, c := range s {
		if !(c >= 'A' && c <= 'Z' || c >= '2' && c <= '7') {
			return ""
		}
	}
	return s
}

func configPath() (string, error) {
	d, err := os.UserConfigDir()
	if err != nil {
		return "", err
	}
	return filepath.Join(d, "ex5remote", "devices.json"), nil
}

func loadDevices(path string) (map[string]device, error) {
	m := map[string]device{}
	b, err := os.ReadFile(path)
	if errors.Is(err, os.ErrNotExist) {
		return m, nil
	}
	if err != nil {
		return nil, err
	}
	return m, json.Unmarshal(b, &m)
}

func saveDevices(path string, m map[string]device) error {
	if err := os.MkdirAll(filepath.Dir(path), 0o700); err != nil {
		return err
	}
	b, _ := json.MarshalIndent(m, "", "  ")
	return os.WriteFile(path, b, 0o600)
}

// addDevice saves addr under its ID. dup is true when that ID is already saved (nothing is written then).
func addDevice(path, addr, name string) (id string, dup bool, err error) {
	label := deviceID(addr)
	key := strings.ReplaceAll(label, "-", "")
	m, err := loadDevices(path)
	if err != nil {
		return "", false, err
	}
	if _, ok := m[key]; ok {
		return label, true, nil
	}
	m[key] = device{Address: addr, Name: name}
	return label, false, saveDevices(path, m)
}

// lookupDevice finds a saved car by its normalized ID (8 characters, no dash).
func lookupDevice(id string) (device, error) {
	path, err := configPath()
	if err != nil {
		return device{}, err
	}
	m, err := loadDevices(path)
	if err != nil {
		return device{}, err
	}
	dev, ok := m[id]
	if !ok {
		return device{}, errors.New("Unknown ID; pair the car first")
	}
	return dev, nil
}

// readLine reads one line byte by byte so nothing after the newline is consumed.
func readLine(r io.Reader) (string, error) {
	var sb strings.Builder
	buf := make([]byte, 1)
	for sb.Len() < 64 {
		if _, err := io.ReadFull(r, buf); err != nil {
			return "", err
		}
		if buf[0] == '\n' {
			return strings.TrimSpace(sb.String()), nil
		}
		sb.WriteByte(buf[0])
	}
	return "", errors.New("reply too long")
}

var replyMsg = map[string]string{
	"NO":     "Wrong code",
	"LOCKED": "Too many wrong codes, wait 10 minutes",

	"OFF": "Car ADB is off; turn it on in the app",
}

// openGate sends the code; on OK it returns the live connection (raw adb bytes follow).
func openGate(ctx context.Context, d dialer, code string) (net.Conn, error) {
	conn, err := d.DialTCPPort(ctx, gatePort)
	if err != nil {
		return nil, fmt.Errorf("network error: %w", err)
	}
	if dl, ok := ctx.Deadline(); ok {
		conn.SetDeadline(dl)
	}
	if _, err := conn.Write([]byte(code + "\n")); err != nil {
		conn.Close()
		return nil, fmt.Errorf("network error: %w", err)
	}
	reply, err := readLine(conn)
	if err != nil {
		conn.Close()
		return nil, fmt.Errorf("network error: %w", err)
	}
	if reply == "OK" {
		conn.SetDeadline(time.Time{})
		return conn, nil
	}
	conn.Close()
	if m, ok := replyMsg[reply]; ok {
		return nil, errors.New(m)
	}
	return nil, fmt.Errorf("unexpected reply %q", reply)
}
