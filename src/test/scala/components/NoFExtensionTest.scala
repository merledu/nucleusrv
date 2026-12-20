package nucleusrv.components

import chisel3._
import chisel3.stage.ChiselStage
import chiseltest._
import org.scalatest.flatspec.AnyFlatSpec

// Regression test for https://github.com/merledu/nucleusrv/issues/106
// Zicsr without F used to fail elaboration because the CSR f_except
// input was only driven when the F extension was enabled.
class NoFExtensionTest extends AnyFlatSpec with ChiselScalatestTester {

  behavior of "Core built without the F extension"

  it should "elaborate InstructionDecode with Zicsr but without F" in {
    ChiselStage.emitVerilog(new InstructionDecode(F = false, Zicsr = true, C = true, TRACE = true))
  }

  it should "still elaborate InstructionDecode with both Zicsr and F" in {
    ChiselStage.emitVerilog(new InstructionDecode(F = true, Zicsr = true, C = true, TRACE = true))
  }

  it should "elaborate the full Core with F and D disabled" in {
    ChiselStage.emitVerilog(new Core()(Configs(F = false, D = false)))
  }

  it should "read fflags as zero when there is no FPU" in {
    test(new InstructionDecode(F = false, Zicsr = true, C = true, TRACE = true)) { dut =>
      // csrrs x1, fflags, x0
      dut.io.id_instruction.poke("h001020f3".U)
      dut.clock.step()
      dut.io.is_csr.get.expect(true.B)
      dut.io.csr_o_data.get.expect(0.U)
    }
  }
}
