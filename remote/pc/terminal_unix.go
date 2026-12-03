//go:build unix

package main

import (
	"os/exec"
	"syscall"
)

// detach puts the terminal in its own session, so closing either side never signals the other.
func detach(c *exec.Cmd) { c.SysProcAttr = &syscall.SysProcAttr{Setsid: true} }
