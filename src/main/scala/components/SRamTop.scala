package nucleusrv.components

import chisel3._
import chisel3.util._
import chisel3.experimental._
import chisel3.util.experimental._

class SRamTop(val programFile:Option[String], val programFile1:Option[String], XLEN:Int,
              withFB:Boolean = false) extends Module {
    val io = IO(new Bundle {
        val req = Flipped(Decoupled(new MemRequestIO(XLEN = XLEN)))
        val rsp = Decoupled(new MemResponseIO(XLEN = XLEN))
        // Framebuffer + UART ports (only present for the dmem instance)
        val clk_pixel     = if (withFB) Some(Input(Clock()))     else None
        val fb_read_addr  = if (withFB) Some(Input(UInt(16.W)))  else None
        val fb_pixel_data = if (withFB) Some(Output(UInt(16.W))) else None
        val uart_rx_byte  = if (withFB) Some(Input(UInt(8.W)))   else None
        val uart_rx_dv    = if (withFB) Some(Input(Bool()))      else None
        val uart_tx_byte  = if (withFB) Some(Output(UInt(8.W)))  else None
        val uart_tx_dv    = if (withFB) Some(Output(Bool()))     else None
    })

    val rst = Wire(Bool())
    rst := reset.asBool

    // A 'cool' state is inserted after each access so the next request is not
    // accepted for one extra cycle. This gives a write one more cycle to become
    // visible before a following load to the same word is issued, which cures
    // the marginal store-to-load hazard on real hardware (writes that commit a
    // cycle late and make a tight read-back return stale data).
    val init :: valid :: cool :: ready :: Nil = Enum(4)
    val state_reg = dontTouch(RegInit(0.U))
    state_reg := MuxCase(state_reg, Vector(
      ((state_reg === init) && !rst) -> ready,
      ((state_reg === valid) && io.rsp.fire) -> cool,
      (state_reg === cool) -> ready,
      ((state_reg === ready) && io.req.fire) -> valid,
      rst -> init
    ))
    io.rsp.valid := state_reg === valid
    io.req.ready := state_reg === ready

    if (withFB) {
        // ---- Pong data memory: SRAM + framebuffer + UART (64-bit) ----
        val mem = Module(new fb_dmem(programFile))
        mem.io.clk_i       := clock
        mem.io.clk_pixel_i := io.clk_pixel.get
        mem.io.rst_i       := rst
        mem.io.csb_i       := !io.req.valid
        mem.io.we_i        := !io.req.bits.isWrite      // 1=read, 0=write
        mem.io.wmask_i     := io.req.bits.activeByteLane
        mem.io.addr_i      := io.req.bits.addrRequest
        mem.io.wdata_i     := io.req.bits.dataRequest
        io.rsp.bits.dataResponse := mem.io.rdata_o

        mem.io.fb_read_addr := io.fb_read_addr.get
        io.fb_pixel_data.get := mem.io.fb_pixel_data
        mem.io.uart_rx_byte := io.uart_rx_byte.get
        mem.io.uart_rx_dv   := io.uart_rx_dv.get
        io.uart_tx_byte.get := mem.io.uart_tx_byte
        io.uart_tx_dv.get   := mem.io.uart_tx_dv
    } else {
        val rdata_0 = Wire(UInt(32.W))
        val sram_0 = Module(new sram_top(programFile = programFile))
        val clk = WireInit(clock.asUInt)

        sram_0.io.clk_i := clk
        sram_0.io.rst_i := rst
        sram_0.io.csb_i := !io.req.valid
        sram_0.io.we_i := DontCare
        sram_0.io.wmask_i := DontCare
        sram_0.io.addr_i := DontCare
        sram_0.io.wdata_i := DontCare
        rdata_0 := sram_0.io.rdata_o
        dontTouch(io.req.valid)

        when(io.req.valid && !io.req.bits.isWrite) {
            sram_0.io.we_i := true.B
            sram_0.io.addr_i := io.req.bits.addrRequest
            rdata_0 := sram_0.io.rdata_o
        } .elsewhen(io.req.valid && io.req.bits.isWrite) {
            sram_0.io.we_i := false.B
            sram_0.io.wmask_i := io.req.bits.activeByteLane(3,0)
            sram_0.io.addr_i := io.req.bits.addrRequest
            sram_0.io.wdata_i := io.req.bits.dataRequest(31,0)
            rdata_0 := DontCare
        } .otherwise {
            rdata_0 := DontCare
        }

        if (XLEN == 64){
            val rdata_1 = Wire(UInt(32.W))
            val sram_1 = Module(new sram_top(programFile = programFile1))
            sram_1.io.clk_i := clk
            sram_1.io.rst_i := rst
            sram_1.io.csb_i := !io.req.valid
            sram_1.io.we_i := DontCare
            sram_1.io.wmask_i := DontCare
            sram_1.io.addr_i := DontCare
            sram_1.io.wdata_i := DontCare
            rdata_1 := sram_1.io.rdata_o

            when(io.req.valid && !io.req.bits.isWrite) {
                sram_1.io.we_i := true.B
                sram_1.io.addr_i := io.req.bits.addrRequest
                rdata_1 := sram_1.io.rdata_o
            } .elsewhen(io.req.valid && io.req.bits.isWrite) {
                sram_1.io.we_i := false.B
                sram_1.io.wmask_i := io.req.bits.activeByteLane(7,4)
                sram_1.io.addr_i := io.req.bits.addrRequest
                sram_1.io.wdata_i := io.req.bits.dataRequest(63,32)
                rdata_1 := DontCare
            } .otherwise {
                rdata_1 := DontCare
            }
            io.rsp.bits.dataResponse := Cat(rdata_1, rdata_0)
        } else {
            io.rsp.bits.dataResponse := rdata_0
        }
    }
}

class SRAMIO extends Bundle {
    val clk_i = Input(Bool())
    val rst_i = Input(Bool())
    val csb_i = Input(Bool())
    val we_i = Input(Bool())
    val wmask_i = Input(UInt(4.W))
    val addr_i = Input(UInt(28.W))
    val wdata_i = Input(UInt(32.W))
    val rdata_o = Output(UInt(32.W))
}

class sram_top(programFile:Option[String] ) extends BlackBox(
    Map("IFILE_IN" -> {if (programFile.isDefined) programFile.get else ""})
) with HasBlackBoxResource {
    val io = IO(new SRAMIO)
    addResource("/sram_top.v")
    addResource("/sram.v")
}

class FBDmemIO extends Bundle {
    val clk_i         = Input(Clock())
    val clk_pixel_i   = Input(Clock())
    val rst_i         = Input(Bool())
    val csb_i         = Input(Bool())
    val addr_i        = Input(UInt(28.W))
    val wdata_i       = Input(UInt(64.W))
    val wmask_i       = Input(UInt(8.W))
    val we_i          = Input(Bool())
    val rdata_o       = Output(UInt(64.W))
    val fb_read_addr  = Input(UInt(16.W))
    val fb_pixel_data = Output(UInt(16.W))
    val uart_rx_byte  = Input(UInt(8.W))
    val uart_rx_dv    = Input(Bool())
    val uart_tx_byte  = Output(UInt(8.W))
    val uart_tx_dv    = Output(Bool())
}

class fb_dmem(programFile:Option[String]) extends BlackBox(
    Map("IFILE_IN" -> {if (programFile.isDefined) programFile.get else ""})
) with HasBlackBoxResource {
    val io = IO(new FBDmemIO)
    addResource("/fb_dmem.v")
}
