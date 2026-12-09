# Glossary

The words this plugin uses in its code, help texts, errors and docs. Modcron's own words (node, flow, Modcron message,
attachment, error output, simulate, working memory) mean what the Modcron Node API says they mean. A simulated run
does all the work and changes nothing outside the message.

**Barcode (1D)** — A code of bars read along one line (EAN, UPC, Code 39, 93, 128, ITF, Codabar), as opposed to a QR
code. QR Read reads one to a picture, and only when *Also try 1D barcodes* is on. _Avoid_: bar code, linear code.

**Code** — One QR code or barcode found in a picture. Its _format_ is the kind ZXing names (`QR_CODE`, `CODE_128`, …).

**Error correction** — How much of a QR code may be damaged or covered and still be read: L about 7 percent, M 15,
Q 25, H 30. A higher level makes a denser code. _Avoid_: redundancy, ECC.

**Limit test** — A test that runs a plugin at the smallest server Modcron is made for (a 128 MB heap, working memory
as a server sizes it) with its largest load at once, and checks the outcome is a result or a refusal in words, never an
exit. _Avoid_: stress test, load test, small-heap test.

**Margin** — The quiet border around a QR code, counted in squares. Scanners expect 4.

**Picture** — The PNG, JPEG or SVG file a node reads or makes, carried as an attachment. QR Read reads PNG and JPEG
only, found by their contents, whatever the attachment's name or type says. _Avoid_: image (in texts for people).

**Reading order** — The order QR Read lists codes: top to bottom by where each code's first corner is, then left to
right.

**Size** — The width and height of a picture QR Make makes, in pixels. A PNG's code is the largest whole number of
pixels for each square that fits.

**Square** — One dark or light dot of a QR code. A code is 21 to 177 squares wide. _Avoid_: module (also a Maven
word), pixel (a square is drawn with several).
