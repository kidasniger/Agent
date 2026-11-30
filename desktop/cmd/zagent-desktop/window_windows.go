//go:build windows

// Fenetre native Windows : WebView2 chargeant l'UI servie par le bridge.
package main

import (
	webview "github.com/jchv/go-webview2"
)

func main() {
	url := startServer()
	w := webview.New(false)
	defer w.Destroy()
	w.SetTitle("ZAgent")
	w.SetSize(1100, 720, webview.HintNone)
	w.Navigate(url)
	w.Run()
}
