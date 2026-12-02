package main

import (
	"os/exec"
	"syscall"
)

// detach: no console for the launcher itself (start and wt open their own window) and its own
// process group, so the terminal and this window never take each other down.
func detach(c *exec.Cmd) {
	const noWindow = 0x08000000 // CREATE_NO_WINDOW
	c.SysProcAttr = &syscall.SysProcAttr{CreationFlags: noWindow | syscall.CREATE_NEW_PROCESS_GROUP}
}
