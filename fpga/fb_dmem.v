// ============================================================================
// File: fpga/fb_dmem.v  (v3 - standard single-edge BRAM for code/data)
// Custom 64-bit data memory for the RV64 NucleusRV Pong system.
//   - 32 KB code/data SRAM (64-bit words)      word 0x0000-0x0FFF
//   - 256x192 RGB565 framebuffer (4 px/64-bit)  word 0x2000-0x4FFF
//   - UART MMIO (button input + tx)             word 0x8000
// The code/data SRAM is a textbook rising-edge synchronous BRAM (write and
// registered read on posedge clk_i), which Vivado and Verilator implement
// identically. The old sram.v used posedge input registers + a NEGEDGE
// read/write with a sim-only #DELAY, which made a load immediately following a
// store to the same address read stale data on real hardware. Framebuffer and
// UART logic are unchanged.
// ============================================================================
/* verilator lint_off WIDTH */
`timescale 1ns / 1ps

module fb_dmem #(
    parameter IFILE_IN = ""          // 64-bit code/data image (makehex64)
)(
    input  wire        clk_i,
    input  wire        clk_pixel_i,   // 25 MHz pixel clock (HDMI read port)
    input  wire        rst_i,

    // CPU 64-bit data interface (addr_i is the 64-bit word index)
    input  wire        csb_i,         // active-low chip select
    input  wire [27:0] addr_i,
    input  wire [63:0] wdata_i,
    input  wire [7:0]  wmask_i,       // per-byte write mask
    input  wire        we_i,          // 1 = read, 0 = write
    output wire [63:0] rdata_o,

    // Framebuffer read port for the HDMI controller (fb_read_addr = pixel index)
    input  wire [15:0] fb_read_addr,
    output wire [15:0] fb_pixel_data,

    // UART hardware ports
    input  wire [7:0]  uart_rx_byte,
    input  wire        uart_rx_dv,
    output reg  [7:0]  uart_tx_byte,
    output reg         uart_tx_dv
);

    // ---- Address decode (64-bit word index) --------------------------------
    wire is_sram = (addr_i < 28'h0000_1000);                         // 0x0..0xFFF
    wire is_fb   = (addr_i >= 28'h0000_2000 && addr_i <= 28'h0000_4FFF);
    wire is_uart = (addr_i == 28'h0000_8000);

    // ---- 32 KB code/data SRAM: 4096 x 64-bit, standard rising-edge BRAM -----
    (* ram_style = "block" *) reg [63:0] mem [0:4095];
    initial begin
        if (IFILE_IN != "") $readmemh(IFILE_IN, mem);
    end

    wire [11:0] sidx = addr_i[11:0];
    wire        sram_we = (!csb_i) && (!we_i) && is_sram;   // write this cycle
    reg [63:0]  sram_rdata;

    always @(posedge clk_i) begin
        if (sram_we) begin                          // byte-masked write
            if (wmask_i[0]) mem[sidx][7:0]   <= wdata_i[7:0];
            if (wmask_i[1]) mem[sidx][15:8]  <= wdata_i[15:8];
            if (wmask_i[2]) mem[sidx][23:16] <= wdata_i[23:16];
            if (wmask_i[3]) mem[sidx][31:24] <= wdata_i[31:24];
            if (wmask_i[4]) mem[sidx][39:32] <= wdata_i[39:32];
            if (wmask_i[5]) mem[sidx][47:40] <= wdata_i[47:40];
            if (wmask_i[6]) mem[sidx][55:48] <= wdata_i[55:48];
            if (wmask_i[7]) mem[sidx][63:56] <= wdata_i[63:56];
        end
        sram_rdata <= mem[sidx];                     // registered read (1-cycle)
    end

    // ---- Framebuffer: 4 banks x 16-bit x 12288 (pixel lane p&3) -------------
    (* ram_style = "block" *) reg [15:0] fb0 [0:12287];
    (* ram_style = "block" *) reg [15:0] fb1 [0:12287];
    (* ram_style = "block" *) reg [15:0] fb2 [0:12287];
    (* ram_style = "block" *) reg [15:0] fb3 [0:12287];
    integer k;
    initial for (k = 0; k < 12288; k = k + 1) begin
        fb0[k] = 16'h001F; fb1[k] = 16'h001F; fb2[k] = 16'h001F; fb3[k] = 16'h001F;
    end

    wire        fb_we   = (!csb_i) && (!we_i) && is_fb;
    wire [13:0] fb_widx = addr_i[14:0] - 15'h2000;   // 0..12287 (15-bit avoids truncation)

    always @(posedge clk_i) begin
        if (fb_we) begin
            if (wmask_i[0] || wmask_i[1]) fb0[fb_widx] <= wdata_i[15:0];
            if (wmask_i[2] || wmask_i[3]) fb1[fb_widx] <= wdata_i[31:16];
            if (wmask_i[4] || wmask_i[5]) fb2[fb_widx] <= wdata_i[47:32];
            if (wmask_i[6] || wmask_i[7]) fb3[fb_widx] <= wdata_i[63:48];
        end
    end

    // HDMI scanout: pixel index -> word = idx>>2, lane = idx[1:0]
    wire [13:0] rd_word = fb_read_addr[15:2];
    reg [15:0] p0_r, p1_r, p2_r, p3_r;
    reg [1:0]  lane_r;
    always @(posedge clk_pixel_i) begin
        p0_r   <= fb0[rd_word];
        p1_r   <= fb1[rd_word];
        p2_r   <= fb2[rd_word];
        p3_r   <= fb3[rd_word];
        lane_r <= fb_read_addr[1:0];
    end
    assign fb_pixel_data = (lane_r == 2'd0) ? p0_r :
                           (lane_r == 2'd1) ? p1_r :
                           (lane_r == 2'd2) ? p2_r : p3_r;

    // ---- UART TX (CPU write to UART address) -------------------------------
    always @(posedge clk_i or posedge rst_i) begin
        if (rst_i) begin
            uart_tx_byte <= 8'd0;
            uart_tx_dv   <= 1'b0;
        end else begin
            uart_tx_dv <= 1'b0;
            if ((!csb_i) && (!we_i) && is_uart) begin
                uart_tx_byte <= wdata_i[7:0];
                uart_tx_dv   <= 1'b1;
            end
        end
    end

    // ---- UART RX latch with ready flag (bit 31 of the low word) ------------
    reg is_uart_read_r;
    always @(posedge clk_i) is_uart_read_r <= (!csb_i) && is_uart && we_i;

    reg       uart_rx_ready;
    reg [7:0] uart_rx_latch;
    always @(posedge clk_i or posedge rst_i) begin
        if (rst_i) begin
            uart_rx_ready <= 1'b0;
            uart_rx_latch <= 8'd0;
        end else if (uart_rx_dv) begin
            uart_rx_latch <= uart_rx_byte;
            uart_rx_ready <= 1'b1;
        end else if (is_uart_read_r) begin
            uart_rx_ready <= 1'b0;
        end
    end

    wire [63:0] uart_rdata = {32'd0, uart_rx_ready, 23'd0, uart_rx_latch};

    // ---- CPU read mux ------------------------------------------------------
    assign rdata_o = is_uart_read_r ? uart_rdata : sram_rdata;

endmodule
