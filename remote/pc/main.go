package main

import (
	"bufio"
	"context"
	"flag"
	"fmt"
	"io"
	"net"
	"os"
	"os/exec"
	"os/signal"
	"strconv"
	"strings"
	"time"

	"github.com/tailscale/tailcat"
)

const usage = `usage:
  ex5remote pair <tailcat-address>
  ex5remote pair <image.png|.jpg|.jpeg|.gif>
  ex5remote pair --clip
  ex5remote connect <ID> [--port 17555]

pair modes:
  <tailcat-address>  paste the address text directly
  <image file>       PNG/JPG/GIF containing a QR code
  --clip             read address or QR image from the Windows clipboard`

func main() { os.Exit(run(os.Args[1:])) }

func run(args []string) int {
	if len(args) == 0 {
		fmt.Fprintln(os.Stderr, usage)
		return 2
	}
	switch args[0] {
	case "pair":
		if len(args) != 2 {
			break
		}
		addr, exitCode := resolveAddr(args[1])
		if exitCode != 0 {
			return exitCode
		}
		return pair(addr)
	case "connect":
		fs := flag.NewFlagSet("connect", flag.ContinueOnError)
		port := fs.Int("port", 17555, "local adb listen port (5555 is often used by an emulator)")
		// allow the ID before or after flags
		var id string
		rest := args[1:]
		if len(rest) > 0 && !strings.HasPrefix(rest[0], "-") {
			id, rest = rest[0], rest[1:]
		}
		if fs.Parse(rest) != nil {
			return 2
		}
		if id == "" && fs.NArg() == 1 {
			id = fs.Arg(0)
		}
		if id == "" {
			break
		}
		return connect(id, *port)
	}
	fmt.Fprintln(os.Stderr, usage)
	return 2
}

func pair(addr string) int {
	addr = strings.TrimSpace(addr)
	if !strings.HasPrefix(addr, "tc") || len(addr) <= 10 {
		fmt.Fprintln(os.Stderr, "Invalid tailcat address")
		return 2
	}
	path, err := configPath()
	if err == nil {
		var m map[string]device
		if m, err = loadDevices(path); err == nil {
			id := deviceID(addr)
			m[strings.ReplaceAll(id, "-", "")] = device{Address: addr}
			if err = saveDevices(path, m); err == nil {
				fmt.Println("Paired. Device ID:", id)
				return 0
			}
		}
	}
	fmt.Fprintln(os.Stderr, "Error:", err)
	return 1
}

func askCode(in *bufio.Reader) (string, error) {
	for {
		fmt.Print("Enter 6-digit code: ")
		line, err := in.ReadString('\n')
		line = strings.TrimSpace(line)
		if len(line) == 6 && strings.Trim(line, "0123456789") == "" {
			return line, nil
		}
		if err != nil {
			return "", err
		}
		fmt.Println("The code must be exactly 6 digits.")
	}
}

func connect(rawID string, port int) int {
	id := normalizeID(rawID)
	if id == "" {
		fmt.Fprintln(os.Stderr, "Invalid ID (expected 8 characters A-Z, 2-7)")
		return 2
	}
	path, err := configPath()
	var m map[string]device
	if err == nil {
		m, err = loadDevices(path)
	}
	if err != nil {
		fmt.Fprintln(os.Stderr, "Error:", err)
		return 1
	}
	dev, ok := m[id]
	if !ok {
		fmt.Fprintln(os.Stderr, "Unknown ID; run pair first")
		return 2
	}
	code, err := askCode(bufio.NewReader(os.Stdin))
	if err != nil {
		fmt.Fprintln(os.Stderr, "Error:", err)
		return 1
	}
	// Listen first: a busy local port must fail before the car gate session is opened.
	target := "127.0.0.1:" + strconv.Itoa(port)
	ln, err := net.Listen("tcp", target)
	if err != nil {
		fmt.Fprintln(os.Stderr, "Error: cannot listen on", target, "-", err, "(try --port)")
		return 1
	}
	defer ln.Close()
	ctx, cancel := context.WithTimeout(context.Background(), 30*time.Second)
	defer cancel()
	conn, err := openGate(ctx, tailcat.NewClient(tailcat.Addr(dev.Address)), code)
	if err != nil {
		fmt.Fprintln(os.Stderr, err)
		return 1
	}
	defer conn.Close()
	fmt.Println("Connected. In another terminal run: adb connect " + target)
	if p, err := exec.LookPath("adb"); err == nil {
		go func() {
			out, _ := exec.Command(p, "connect", target).CombinedOutput()
			fmt.Print(string(out))
		}()
	}
	sig := make(chan os.Signal, 1)
	signal.Notify(sig, os.Interrupt)
	go func() { <-sig; conn.Close(); ln.Close() }()
	// Do not keep the car session open forever if no local adb client shows up.
	if tl, ok := ln.(*net.TCPListener); ok {
		tl.SetDeadline(time.Now().Add(60 * time.Second))
	}
	local, err := ln.Accept()
	if err != nil {
		return 1
	}
	ln.Close()
	bridge(local, conn)
	fmt.Println("Session ended")
	return 0
}

// bridge copies both ways until either side ends.
func bridge(a, b net.Conn) {
	done := make(chan struct{}, 2)
	cp := func(dst, src net.Conn) { io.Copy(dst, src); done <- struct{}{} }
	go cp(a, b)
	go cp(b, a)
	<-done
	a.Close()
	b.Close()
	<-done
}

// resolveAddr turns a pair argument into a tailcat address string.
// Detection order: --clip flag, existing regular file (image QR), raw address text.
func resolveAddr(arg string) (string, int) {
	if arg == "--clip" {
		return resolveFromClip()
	}
	if info, err := os.Stat(arg); err == nil && info.Mode().IsRegular() {
		a, err := readQRFile(arg)
		if err != nil {
			fmt.Fprintln(os.Stderr, "QR decode error:", err)
			return "", 1
		}
		return a, 0
	}
	return arg, 0
}

// resolveFromClip reads the tailcat address from the Windows clipboard.
// It uses the injectable clipReader (see qr.go).
func resolveFromClip() (string, int) {
	tmpDir, err := os.MkdirTemp("", "ex5remote-clip-*")
	if err != nil {
		fmt.Fprintln(os.Stderr, "Error:", err)
		return "", 1
	}
	defer os.RemoveAll(tmpDir)
	text, imgPath, err := clipReader(tmpDir)
	if err != nil {
		fmt.Fprintln(os.Stderr, err)
		return "", 1
	}
	if text != "" {
		return strings.TrimSpace(text), 0
	}
	// imgPath is set: decode the QR from the temp PNG.
	a, err := readQRFile(imgPath)
	if err != nil {
		fmt.Fprintln(os.Stderr, "QR decode error:", err)
		return "", 1
	}
	return a, 0
}
