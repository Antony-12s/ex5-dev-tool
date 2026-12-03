package main

import (
	"errors"
	"strings"
)

const maxNameLen = 24

// renameDevice changes the display name of a saved car. id is the 8-character key (no dash).
func renameDevice(path, id, name string) error {
	name = strings.TrimSpace(name)
	if name == "" {
		return errors.New("The name cannot be empty")
	}
	if len([]rune(name)) > maxNameLen {
		return errors.New("The name is too long (24 characters at most)")
	}
	m, err := loadDevices(path)
	if err != nil {
		return err
	}
	dev, ok := m[id]
	if !ok {
		return errors.New("This car is no longer saved")
	}
	dev.Name = name
	m[id] = dev
	return saveDevices(path, m)
}

// removeDevice forgets a saved car (its address is deleted from this PC).
func removeDevice(path, id string) error {
	m, err := loadDevices(path)
	if err != nil {
		return err
	}
	if _, ok := m[id]; !ok {
		return errors.New("This car is no longer saved")
	}
	delete(m, id)
	return saveDevices(path, m)
}
