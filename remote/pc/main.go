package main

import (
	"bufio"
	"context"
	"flag"
	"fmt"
	"os"
	"os/signal"
	"strconv"
	"strings"

	"github.com/tailscale/tailcat"
)

const usage = `usage:
  ex5remote                          open the window (same as: ex5remote gui)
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
	if len(args) == 0 || args[0] == "gui" {
		return runGUI()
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
	if !validAddress(addr) {
		fmt.Fprintln(os.Stderr, "Invalid tailcat address")
		return 2
	}
	path, err := configPath()
	if err != nil {
		fmt.Fprintln(os.Stderr, "Error:", err)
		return 1
	}
	id, dup, err := addDevice(path, addr, "EX5")
	if err != nil {
		fmt.Fprintln(os.Stderr, "Error:", err)
		return 1
	}
	if dup {
		fmt.Println("Already paired. Device ID:", id)
	} else {
		fmt.Println("Paired. Device ID:", id)
	}
	return 0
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
	dev, err := lookupDevice(id)
	if err != nil {
		fmt.Fprintln(os.Stderr, "Error:", err)
		return 2
	}
	code, err := askCode(bufio.NewReader(os.Stdin))
	if err != nil {
		fmt.Fprintln(os.Stderr, "Error:", err)
		return 1
	}
	ctx, stop := signal.NotifyContext(context.Background(), os.Interrupt)
	defer stop()
	s, err := startSession(ctx, tailcat.NewClient(tailcat.Addr(dev.Address)), code, "127.0.0.1:"+strconv.Itoa(port))
	if err != nil {
		fmt.Fprintln(os.Stderr, err)
		return 1
	}
	fmt.Println("Connected. In another terminal run: adb connect " + s.Target)
	err = s.serve(ctx, func(state, msg string) {
		if state == "adb" && msg != "" {
			fmt.Println(msg)
		}
	})
	if err != nil && ctx.Err() == nil {
		fmt.Fprintln(os.Stderr, err)
		return 1
	}
	fmt.Println("Session ended")
	return 0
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
