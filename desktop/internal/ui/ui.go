// Package ui : interface embarquee de l'application ZAgent desktop.
//
// La page unique reproduit fidelement l'experience console de zagent :
// memes libelles ("vous", "zagent", "outil"), memes couleurs (cyan, vert,
// jaune, rouge, gris), memes messages d'information, memes confirmations
// avec diff. Aucun emoji : la mise en page repose sur la typographie,
// les couleurs et l'alignement, comme la version console avec rich.
package ui

import (
	"embed"
	_ "embed"
)

//go:embed index.html
var indexHTML []byte

// IndexHTML : page de l'application (servie par le bridge).
var IndexHTML = indexHTML

// conserve embed utilise meme si embed.FS n'est pas necessaire.
var _ embed.FS
