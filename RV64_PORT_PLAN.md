# Pong on NucleusRV RV64 — Port Plan & Design Notes

Goal: run the same Pong game (working on the RV32 branch `nrv-ping-pong`) on the
RV64 core, on Zybo Z7-10 with HDMI output and external Pmod push buttons.

Branch: `nrv64-ping-pong`, created from `rv64gc/dev` (XLEN = 64).

Status:
- STEP 1 DONE — RV64 `Top.v` generates cleanly; memory bus widths confirmed.
- STEP 2 DESIGNED (below) — not yet implemented.

---

## 1. RV64 core facts (confirmed)

- `src/main/scala/components/Configs.scala`: `XLEN = 64`.
- `src/main/scala/components/MemIO.scala`:
  - `MemRequestIO`: `addrRequest` = 32-bit, `dataRequest` = XLEN-bit, `activeByteLane` = XLEN/8-bit.
  - `MemResponseIO`: `dataResponse` = XLEN-bit.
- `Top.scala`: `imem = SRamTop(XLEN=32)`, `dmem = SRamTop(XLEN=config.XLEN=64)`.
  - **imem bus = 32-bit**, **dmem bus = 64-bit** (the framebuffer lives on dmem).
- RV64 `SRamTop` (generated) implements the 64-bit dmem as **two 32-bit `sram_top` banks**:
  - `sram_0` = `dataRequest[31:0]`, `wmask = activeByteLane[3:0]`
  - `sram_1` = `dataRequest[63:32]`, `wmask = activeByteLane[7:4]`
  - same `addr_i = addrRequest[27:0]`, read back as `{rdata_1, rdata_0}`.
- dmem byte→word address (from `MemoryFetch.scala`, seen in generated `Top.v`):
  `addrRequest = (aluResult & 0x3FFFFFFF) >> 3`  → **64-bit word index** (RV32 was `>> 2`).

Generate Verilog:
```
sbt "runMain nucleusrv.components.NRVDriver --target-dir generated_rv64"
```
(produces `Top.v`, generic `sram.v`, generic `sram_top.v`). `generated_rv64/` is scratch.

---

## 2. Memory map for RV64 (64-bit words)

| Region          | Byte addr (C)      | 64-bit word index | Notes                         |
|-----------------|--------------------|-------------------|-------------------------------|
| Code + Data SRAM| `0x00000-0x07FFF`  | `0x0000-0x0FFF`   | from hex (64-bit words)       |
| Framebuffer     | `0x10000-0x27FFF`  | `0x2000-0x4FFF`   | 4 pixels / 64-bit word        |
| UART MMIO       | `0x40000`          | `0x8000`          | input (buttons) + tx          |

C keeps `FB_BASE=0x10000`, `UART_BASE=0x40000` (unchanged from RV32); only the HW
word-decode changes.

Framebuffer pixel `p` (0..49151): word = `0x2000 + (p>>2)`, lane = `p & 3`.

| lane (`p&3`) | 64-bit bits | bank / half   | wmask bytes |
|--------------|-------------|---------------|-------------|
| 0            | `[15:0]`    | sram_0 low    | `[1:0]`     |
| 1            | `[31:16]`   | sram_0 high   | `[3:2]`     |
| 2            | `[47:32]`   | sram_1 low    | `[5:4]`     |
| 3            | `[63:48]`   | sram_1 high   | `[7:6]`     |

Framebuffer = **4 banks of 16-bit × 12288**. HDMI scanout selects the bank by `p&3`.

---

## 3. How RV32 did it (reference — reuse the approach)

RV32 did NOT add the framebuffer in Chisel. The flow was:
1. Generate base `Top.v`.
2. **Hand-edit the generated `Top.v`** to add `fb_read_addr / fb_pixel_data /
   uart_rx_byte / uart_rx_dv / uart_tx_byte / uart_tx_dv` ports to the dmem
   `SRamTop` instance and up to the `Top` module ports.
3. Supply a **custom `sram_top.v`** (hand-written) with SRAM + framebuffer + UART.
4. FPGA wrapper `zybo_nrv_top.v` + HDMI (`hdmi_tx.v`, `tmds_encoder.v`,
   `clk_wiz_0.v`, VGA timing) instantiate `Top` and drive HDMI.

RV32 reference files to port (on branch `nrv-ping-pong`, `fpga/`):
`zybo_nrv_top.v`, `hdmi_tx.v`, `tmds_encoder.v`, `clk_wiz_0.v`, `sram_top.v`,
`sram.v`, `zybo_hdmi.xdc`, and `sw/pong/*`.

---

## 4. Implementation steps (remaining)

1. Write **`fb_dmem.v`** — one custom 64-bit memory for the dmem:
   - 64-bit iface: `clk, csb, we, wmask[7:0], addr[27:0], wdata[63:0], rdata[63:0]`.
   - Code/data SRAM (64-bit words, `$readmemh` 64-bit hex) for word `0x0-0x0FFF`.
   - Framebuffer: 4 × (16-bit BRAM × 12288) for word `0x2000-0x4FFF`; CPU write
     steers each 16-bit `sh` via `wmask` to the correct lane; HDMI 16-bit read port.
   - UART reg at word `0x8000`: read `{ready(bit63 or bit31), ..., rx_byte}`,
     write → tx. (Decide bit for ready; C reads via `uint32_t`/`uint64_t`.)
2. Hand-edit generated `Top.v`: dmem `SRamTop` uses `fb_dmem` (replace the two
   generic banks); thread `fb_read_addr/fb_pixel_data/uart_*` up to `Top` ports.
3. Port FPGA wrapper from RV32: `zybo_nrv_top.v` (+ `hdmi_tx.v`, `tmds_encoder.v`,
   `clk_wiz_0.v`, VGA timing) + `zybo_hdmi.xdc` (Pmod buttons V12/W16, pulldown).
4. Software port (`sw/pong/`):
   - `Makefile`: `riscv64-unknown-elf-`, `-march=rv64gc -mabi=lp64d`,
     keep `-O2 -ffreestanding -nostdlib -fno-jump-tables`.
   - `link.ld`: `elf64-littleriscv`, SRAM 32 KB.
   - `start.S`: 64-bit `sp` at top of SRAM.
   - **`makehex.py`**: emit **64-bit** words (8 bytes/line) — new/parameterized.
   - `pong.c`: same game; confirm `uint16_t* fb` 16-bit stores + UART read bit.
5. Vivado project (recreate; the RV32 one was `/home/hshoaib/project_3`, not in repo),
   build bitstream, flash, debug.

---

## 5. RV32-core quirks (verify whether RV64 shares them)

On the RV32 core these caused hangs/crashes and shaped the C code:
- `volatile` globals for control state → **hung** the core (used non-volatile).
- **Jump tables** (switch) → crash; used `-fno-jump-tables` + if/else.
- Blocking delays / pause state-machines → hung; used redraw-every-frame loop.

The RV64 core is different and may NOT share these; re-test before assuming.

---

## 6. Wiring (unchanged from RV32)

External push buttons on **Pmod JE**, active-high (internal pulldown):
- `btn_up`  = **V12** (je[1]) — paddle up
- `btn_dn`  = **W16** (je[2]) — paddle down
Each button wired between its signal pin and Pmod **3.3V**.
