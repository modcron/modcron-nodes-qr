# Modcron QR code nodes

A [Modcron](https://github.com/modcron) plugin with two nodes:

- **QR Make** turns text (or a value from the Modcron message) into a QR code and attaches it as a **PNG** or **SVG** picture.
- **QR Read** reads the QR codes in an attached **PNG** or **JPEG** picture and says what they contain. With *Also try 1D barcodes* it reads common barcodes too.

Both work on the message in memory: they read and write no files, call no service and need no network, so both are safe to simulate, and a simulated run does all the work.

**Beta.** Tested with pictures made by the tests (generated, turned, grainy, inverted, transparent, JPEG) and run once on a Modcron server. Never tried on real photographs from phones or cameras, nor with printed codes, so how well it reads those is not yet known.

Contains ZXing core (Apache-2.0), shaded and moved to `com.modcron.nodes.qr.zxing`. See [NOTICE](NOTICE) and `META-INF/LICENSES/` in the jar. Words are in [GLOSSARY.md](GLOSSARY.md); the decisions behind the limits are in [docs/adr](docs/adr).

## QR Make

| Setting | Default | What it does |
|---|---|---|
| Text | `{{payload.text}}` | What the code says. `{{path}}` takes a value from the Modcron message. At most 4,000 characters. |
| Format | png | `png` (pixels) or `svg` (a drawing that stays sharp at any size). |
| Size | 300 | Width and height in pixels, 1 to 4,096. |
| Margin | 4 | The quiet border, in squares, 0 to 32. |
| Error correction | M | L, M, Q or H: about 7, 15, 25 or 30 percent of the code may be damaged and still read. Higher is denser. |
| Dark colour, Light colour | `#000000`, `#ffffff` | Two hex values (`#0af` works). Dark on light is read best. |
| File name | `qr.png` / `qr.svg` | The attachment's name. |
| Result path | `payload.qr` | Where a short description of the picture is written: name, format, width, height, bytes, squares, error correction. |

A PNG is drawn in whole pixels for each square of the code, so the code is the largest whole multiple that fits in *Size*, centred on the light colour. A *Size* too small for the code is refused and the error says how many pixels it needs. A SVG is drawn to scale and has no such limit.

Plain ASCII text is stored as it is; anything else is stored as UTF-8 and marked so.

## QR Read

| Setting | Default | What it does |
|---|---|---|
| Attachment name | empty | The attachment to read. Empty: the first attachment that is a PNG or JPEG, found by its contents rather than its name. |
| Also try 1D barcodes | off | Adds EAN-13, EAN-8, UPC-A, UPC-E, Code 39, Code 93, Code 128, ITF and Codabar, upright or on their side. One barcode is read for each picture; every QR code is read. |
| Largest picture (MiB) | 8 | The largest picture file, 1 to 32. |
| Most megapixels | 4 | The most pixels (width times height), in millions, 1 to 20. No side may pass 16,384. |
| Result path | `payload.qr` | Where the result is written. |

The result is `{found, count, text, format, codes: [{text, format}]}`, the codes in reading order (top to bottom, then left to right); `text` and `format` are those of the first. Turned, tilted, grainy and light-on-dark codes are tried. **A picture with no code in it is not an error:** it leaves by `out` with `found: false` and an empty `codes`.

What leaves by the error output, in words, with the message unchanged: no attachment (or none of the name given); an attachment that is not a PNG or JPEG; a picture that cannot be decoded; a picture over a limit (the error names the setting); no working memory for the picture.

The text of a code is passed on as read. A code can say anything, and anyone who can show the server a picture chooses it, so treat it as input from outside.

## Memory

Limits are checked from the picture's **header**, before anything is decoded. A picture is then read a strip of rows at a time, keeping one byte of brightness for each pixel, and its working memory is reserved first (a node waits for memory held by other work, so two at once take turns). On the smallest server Modcron is made for (a 128 MB heap), QR Make at 4,096 pixels, QR Read at 4 megapixels with and without barcodes, 4 megapixels of static, and QR Read at its 20 megapixel setting, all at once, each end in a result or a refusal in words about memory, never an exit (`LimitTest`).

## Build

Needs Java 26 or newer, Maven, and the Modcron Node API and test kit in the local Maven repository.

```sh
mvn verify
```

This runs the tests, builds `target/modcron-nodes-qr-<version>.jar` and checks the jar (licences, relocated library, descriptor). Install the jar in the Plugins tab of a Modcron server, or copy it to its `plugins` folder.

## Licence

Apache License 2.0, copyright 2026 Luumo Factory Limited. See [LICENSE](LICENSE) and [NOTICE](NOTICE).
