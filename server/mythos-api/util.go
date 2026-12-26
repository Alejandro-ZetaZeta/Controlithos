package main

import (
	"encoding/json"
	"math"
	"os"
	"strconv"
	"strings"
)

func readText(path string) (string, error) {
	b, err := os.ReadFile(path)
	if err != nil {
		return "", err
	}
	return string(b), nil
}

func fnum(m map[string]any, key string) (float64, bool) {
	v, ok := m[key]
	if !ok || v == nil {
		return 0, false
	}
	switch x := v.(type) {
	case float64:
		if math.IsNaN(x) || math.IsInf(x, 0) {
			return 0, false
		}
		return x, true
	case int:
		return float64(x), true
	case int64:
		return float64(x), true
	case json.Number:
		f, err := x.Float64()
		return f, err == nil
	}
	return 0, false
}

func inum(m map[string]any, key string) int {
	f, ok := fnum(m, key)
	if !ok {
		return 0
	}
	return int(f)
}

func round(v float64, nd int) float64 {
	if math.IsNaN(v) || math.IsInf(v, 0) {
		return 0
	}
	p := math.Pow(10, float64(nd))
	return math.Round(v*p) / p
}

func mapFloat(m map[string]any, key string) map[string]float64 {
	out := map[string]float64{}
	raw, ok := m[key]
	if !ok || raw == nil {
		return out
	}
	obj, ok := raw.(map[string]any)
	if !ok {
		return out
	}
	for k, v := range obj {
		if f, ok := v.(float64); ok {
			out[k] = f
		}
	}
	return out
}

func parseFloat(s string) (float64, bool) {
	f, err := strconv.ParseFloat(strings.TrimSpace(s), 64)
	return f, err == nil
}
