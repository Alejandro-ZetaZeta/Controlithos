//go:build linux

package main

import "syscall"

func readStatfs(path string) (totalGB, usedGB, freeGB, usedPct float64) {
	var st syscall.Statfs_t
	if err := syscall.Statfs(path, &st); err != nil {
		return 0, 0, 0, 0
	}
	bsize := float64(st.Bsize)
	total := float64(st.Blocks) * bsize
	free := float64(st.Bavail) * bsize
	used := float64(st.Blocks-st.Bfree) * bsize
	totalGB = round(total/1073741824, 2)
	usedGB = round(used/1073741824, 2)
	freeGB = round(free/1073741824, 2)
	if used+free > 0 {
		usedPct = round(100*used/(used+free), 1)
	}
	return
}

func readDiskSpace() (totalGB, usedGB, freeGB, usedPct float64) {
	return readStatfs("/")
}
