//go:build !linux

package main

func readStatfs(path string) (totalGB, usedGB, freeGB, usedPct float64) {
	return 0, 0, 0, 0
}

func readDiskSpace() (totalGB, usedGB, freeGB, usedPct float64) {
	return 0, 0, 0, 0
}
