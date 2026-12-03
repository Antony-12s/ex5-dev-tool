package main

import (
	"os/exec"
	"syscall"
)

// hideConsole keeps scrcpy (a console program) from opening a console window next to its video window.
func hideConsole(cmd *exec.Cmd) {
	cmd.SysProcAttr = &syscall.SysProcAttr{CreationFlags: 0x08000000} // CREATE_NO_WINDOW
}
