# RV64 Pong build.
# Toolchain: riscv64-unknown-elf- (rv64gc / lp64d).
# Produces two memory images of the SAME program:
#   pong_imem.hex - 32-bit words for the 32-bit instruction memory
#   pong_dmem.hex - 64-bit words for the 64-bit data memory (framebuffer bus)

CROSS_COMPILE ?= riscv64-unknown-elf-
CC = $(CROSS_COMPILE)gcc
OBJCOPY = $(CROSS_COMPILE)objcopy
OBJDUMP = $(CROSS_COMPILE)objdump

CFLAGS = -march=rv64imc_zicsr -mabi=lp64 -O2 -ffreestanding -nostdlib -fno-jump-tables
LDFLAGS = -T link.ld -nostdlib

OBJS = start.o pong.o

all: pong_imem.hex pong_dmem.hex

%.o: %.S
	$(CC) $(CFLAGS) -c $< -o $@

%.o: %.c
	$(CC) $(CFLAGS) -c $< -o $@

pong.elf: $(OBJS) link.ld
	$(CC) $(LDFLAGS) $(OBJS) -o $@

pong.bin: pong.elf
	$(OBJCOPY) -O binary $< $@

pong_imem.hex: pong.bin
	python3 ../../tools/makehex.py $< 8192 > $@

pong_dmem.hex: pong.bin
	python3 ../../tools/makehex64.py $< 4096 > $@

clean:
	rm -f *.o *.elf *.bin *.hex

.PHONY: all clean
