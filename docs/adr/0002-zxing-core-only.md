# 0002 ZXing core is bundled, without its Java SE extras

**Status:** Accepted

**Context:** ZXing comes as `core` (the codecs) and `javase` (helpers around `BufferedImage`, which need AWT).

**Decision:** Only `core` is shaded in and relocated. QR Read gives the decoder its own byte-per-pixel source (the
strips of ADR 0001), and QR Make draws its own two-colour PNG and SVG with the JDK's `javax.imageio`. Rejected:
`javase`'s `BufferedImageLuminanceSource` (it copies the whole picture through full-colour pixels, which is the memory
cost ADR 0001 avoids) and `MatrixToImageWriter` (it needs a full-colour image of the output's size).

**Consequences:** One third-party library, one licence text in `META-INF/LICENSES/`. ZXing's own multi-barcode reader
is not used either, as it cuts the picture into pieces and copies each; QR Read uses ZXing's QR reader for several codes
and reads one barcode when asked.
