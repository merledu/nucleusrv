package nucleusrv.components

case class Configs(
    XLEN    : Int     = 64,

    M       : Boolean = true,
    A       : Boolean = false,
    F       : Boolean = false,
    D       : Boolean = false,
    C       : Boolean = true,
    Zicsr   : Boolean = true,

    TRACE   : Boolean = true,

    HARTID  : Int     = 1,
    ARCHID  : Int     = 1
)
