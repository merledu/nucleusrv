#!/usr/bin/env python3
# Emit 64-bit little-endian hex words (16 hex chars/line) for the RV64 dmem.
from sys import argv

binfile = argv[1]
nwords = int(argv[2])

with open(binfile, "rb") as f:
    bindata = f.read()

# pad to a multiple of 8 bytes (one 64-bit word)
while len(bindata) % 8 != 0:
    bindata += b"\x00"

assert len(bindata) <= 8 * nwords

for i in range(nwords):
    if i < len(bindata) // 8:
        w = bindata[8 * i : 8 * i + 8]
        print("%02x%02x%02x%02x%02x%02x%02x%02x" %
              (w[7], w[6], w[5], w[4], w[3], w[2], w[1], w[0]))
    else:
        print("0")
