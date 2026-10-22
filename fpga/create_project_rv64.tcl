# ============================================================================
# Vivado project builder for RV64 NucleusRV Pong (Zybo Z7-10).
# Usage (from the repo root or the fpga/ dir):
#   vivado -mode batch -source fpga/create_project_rv64.tcl
# Produces the bitstream at:
#   nrv64_pong/nrv64_pong.runs/impl_1/zybo_nrv_top.bit
# ============================================================================

set origin  [file normalize [file dirname [info script]]]   ;# the fpga/ dir
set proj    "nrv64_pong"
set projdir [file normalize "$origin/../$proj"]
set part    "xc7z010clg400-1"                                ;# Zybo Z7-10

create_project $proj $projdir -part $part -force

# --- design sources (Verilog) ---
add_files -norecurse [list \
  "$origin/zybo_nrv_top.v" \
  "$origin/Top.v" \
  "$origin/fb_dmem.v" \
  "$origin/sram_top.v" \
  "$origin/sram.v" \
  "$origin/hdmi_tx.v" \
  "$origin/tmds_encoder.v" \
  "$origin/clk_wiz_0.v" \
]

# --- memory init files (read by $readmemh during elaboration) ---
add_files -norecurse [list \
  "$origin/pong_imem.hex" \
  "$origin/pong_dmem.hex" \
]
set_property file_type {Memory Initialization Files} [get_files "$origin/pong_imem.hex"]
set_property file_type {Memory Initialization Files} [get_files "$origin/pong_dmem.hex"]

# --- constraints ---
add_files -fileset constrs_1 -norecurse "$origin/zybo_hdmi.xdc"

# the generic sram_top.v is SystemVerilog (logic / always_ff)
set_property file_type SystemVerilog [get_files "$origin/sram_top.v"]

set_property top zybo_nrv_top [current_fileset]
update_compile_order -fileset sources_1

# --- build ---
launch_runs synth_1 -jobs 4
wait_on_run synth_1
launch_runs impl_1 -to_step write_bitstream -jobs 4
wait_on_run impl_1

puts "BUILD_STATUS: [get_property STATUS [get_runs impl_1]]"
puts "BITSTREAM: $projdir/$proj.runs/impl_1/zybo_nrv_top.bit"
