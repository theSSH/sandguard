//go:build tools

// Keeps golang.org/x/mobile in go.mod: `gomobile bind` resolves the binding
// runtime from this module, but nothing in the package imports it directly.
package sandguardproxy

import _ "golang.org/x/mobile/bind"
