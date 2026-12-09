# 0001 A picture is checked from its header, then read in strips

**Status:** Accepted

**Context:** QR Read takes pictures from outside. A small PNG can be tens of thousands of pixels wide, and decoding
one to full colour (four bytes a pixel) would take more memory than a 128 MB server can give. The usual route (decode
the whole picture to an image, then give it to the decoder) also copies it.

**Decision:** The pixel count is read from the header and refused over *Most megapixels* (and any side over 16,384)
before anything is decoded. Working memory is reserved first, for one brightness byte per pixel plus a copy for the
inverted (and, for barcodes, turned) search. The picture is then decoded a strip of rows at a time into that one array
of bytes, and the decoder reads the array in place. Transparent pixels are read as white. Rejected: decoding to a full
image (four bytes a pixel, and a copy); a pixel limit alone with no memory reservation (two large pictures at once
would take the server's memory unnoticed).

**Consequences:** Each strip is decoded from the start of the picture, so a large picture costs a few times its
decoding time. Memory follows the pixel count, not the file size, so both limits are settings.
