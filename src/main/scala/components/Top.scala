package nucleusrv.components
import chisel3._
import chisel3.stage.ChiselStage
import nucleusrv.tracer._


class Top(programFile:Option[String], dataFile:Option[String], dataFile1:Option[String]) extends Module{

  val io = IO(new Bundle() {
    val pin = Output(UInt(32.W))
    // Pong display + input (connected to the dmem framebuffer/UART)
    val clk_pixel     = Input(Clock())
    val fb_read_addr  = Input(UInt(16.W))
    val fb_pixel_data = Output(UInt(16.W))
    val uart_rx_byte  = Input(UInt(8.W))
    val uart_rx_dv    = Input(Bool())
    val uart_tx_byte  = Output(UInt(8.W))
    val uart_tx_dv    = Output(Bool())
    val rvfi = new TracerO
  })

  implicit val config:Configs = Configs()

  val core: Core = Module(new Core())
  core.io.stall := false.B

  val dmem = Module(new SRamTop(programFile = dataFile, programFile1 = dataFile1,
                                XLEN = config.XLEN, withFB = true))
  val imem = Module(new SRamTop(programFile = programFile, programFile1 = None, XLEN = 32))

  /*  Imem Interceonnections  */
  core.io.imemRsp <> imem.io.rsp
  imem.io.req <> core.io.imemReq


  /*  Dmem Interconnections  */
  core.io.dmemRsp <> dmem.io.rsp
  dmem.io.req <> core.io.dmemReq

  /*  Framebuffer + UART threading to the top-level ports  */
  dmem.io.clk_pixel.get    := io.clk_pixel
  dmem.io.fb_read_addr.get := io.fb_read_addr
  io.fb_pixel_data         := dmem.io.fb_pixel_data.get
  dmem.io.uart_rx_byte.get := io.uart_rx_byte
  dmem.io.uart_rx_dv.get   := io.uart_rx_dv
  io.uart_tx_byte          := dmem.io.uart_tx_byte.get
  io.uart_tx_dv            := dmem.io.uart_tx_dv.get

  io.pin := core.io.pin

  if (config.TRACE) {
    val tracer = Module(new Tracer)
    tracer.rvfi_i <> core.io.rvfi.get
    io.rvfi <> tracer.rvfi_o
  }
}

object NRVDriver {
  // generate verilog
  def main(args: Array[String]): Unit = {
      val IMem = if (args.contains("--imem")) Some(args(args.indexOf("--imem") + 1)) else None
      val DMem = if (args.contains("--dmem")) Some(args(args.indexOf("--dmem") + 1)) else None
      val DMem1 = if (args.contains("--dmem1")) Some(args(args.indexOf("--dmem1") + 1)) else None
      new ChiselStage().emitVerilog(
        new Top(IMem, DMem, DMem1),
        if (args.contains("--target-dir")) args.slice(
          args.indexOf("--target-dir"),
          args.indexOf("--target-dir") + 2
        ) else Array()
      )
  }
}
