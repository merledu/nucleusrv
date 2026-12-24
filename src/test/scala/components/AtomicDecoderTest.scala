package nucleusrv.components

import chisel3._
import chiseltest._
import org.scalatest.flatspec.AnyFlatSpec

class AtomicDecoderTest extends AnyFlatSpec with ChiselScalatestTester {

  behavior of "AtomicDecoder"

  it should "decode LR, SC, and AMO instructions correctly" in {
    test(new AtomicDecoder).withAnnotations(Seq(WriteVcdAnnotation)) { dut =>

        def makeInstr(funct5: String, funct3: String = "010", opcode: String = "0101111"): BigInt = {
          // funct5(31–27) + aq(26)=0 + rl(25)=0 + rs2(24–20)=00000 + rs1(19–15)=00000
          // + funct3(14–12) + rd(11–7)=00000 + opcode(6–0)
          val bin = funct5 + "00" + "00000" + "00000" + funct3 + "00000" + opcode
          BigInt(bin, 2)
        }


      // LR.W (funct5=00010)
      dut.io.instr.poke(makeInstr("00010").U)
      dut.clock.step()
      dut.io.out.isLR.expect(true.B)
      dut.io.out.isSC.expect(false.B)
      dut.io.out.isAMO.expect(false.B)

      // SC.W (funct5=00011)
      dut.io.instr.poke(makeInstr("00011").U)
      dut.clock.step()
      dut.io.out.isLR.expect(false.B)
      dut.io.out.isSC.expect(true.B)
      dut.io.out.isAMO.expect(false.B)

      // The decoder passes funct5 through as amoOp, and AMOALU decodes those same
      // encodings, so each operation's amoOp is its own funct5.
      val amoFunct5 = Seq(
        "00000", // AMOADD.W
        "00001", // AMOSWAP.W
        "00100", // AMOXOR.W
        "01000", // AMOOR.W
        "01100", // AMOAND.W
        "10000", // AMOMIN.W
        "10100", // AMOMAX.W
        "11000", // AMOMINU.W
        "11100"  // AMOMAXU.W
      )
      for (funct5 <- amoFunct5) {
        dut.io.instr.poke(makeInstr(funct5).U)
        dut.clock.step()
        dut.io.out.isLR.expect(false.B)
        dut.io.out.isSC.expect(false.B)
        dut.io.out.isAMO.expect(true.B)
        dut.io.out.amoOp.expect(BigInt(funct5, 2).U)
      }

      // Invalid opcode
      dut.io.instr.poke("b00000000000000000000000000000000".U)
      dut.clock.step()
      dut.io.out.isLR.expect(false.B)
      dut.io.out.isSC.expect(false.B)
      dut.io.out.isAMO.expect(false.B)
    }
  }
}
