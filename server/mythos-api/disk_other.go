//go:build !linux

package main

func readDiskSpace() (totalGB, usedGB, freeGB, usedPct float64) {
	return 0, 0, 0, 0
}
