package main

import "errors"

// renameCar and deleteCar take the ID as shown in the window (with the dash).
func (g *gui) renameCar(id, name string) error {
	key := normalizeID(id)
	if key == "" {
		return errors.New("Invalid Device ID")
	}
	path, err := configPath()
	if err != nil {
		return err
	}
	return renameDevice(path, key, name)
}

func (g *gui) deleteCar(id string) error {
	path, err := configPath()
	if err != nil {
		return err
	}
	return g.deleteWith(path, id)
}

// deleteWith refuses while a session is open, so a car in use is never forgotten under the connection.
func (g *gui) deleteWith(path, id string) error {
	key := normalizeID(id)
	if key == "" {
		return errors.New("Invalid Device ID")
	}
	g.mu.Lock()
	busy := g.cancel != nil
	g.mu.Unlock()
	if busy {
		return errors.New("Disconnect before deleting a car")
	}
	return removeDevice(path, key)
}
