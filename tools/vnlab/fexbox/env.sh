# Sourced by fexbox.sh: emulator_env <config> sets the emulator DLL ($dll_name) and exactly the variables the app sends
# for that setting (FEXCorePresetManager.getEnvVars; Box64PresetManager + WowBox64Env for WoWBox64).
CONFIGS="${CONFIGS:-fex-stab fex-compat fex-inter fex-perf fex-extreme fex-custom vn-none vn-loads vn-full vn-x87 stock044}"

fexv() {    # TSO VECTORTSO MEMCPYSETTSO HALFBARRIER X87REDUCED MULTIBLOCK
  export FEX_TSOENABLED=$1 FEX_VECTORTSOENABLED=$2 FEX_MEMCPYSETTSOENABLED=$3 FEX_HALFBARRIERTSOENABLED=$4 \
    FEX_X87REDUCEDPRECISION=$5 FEX_MULTIBLOCK=$6
}

wowbox() {  # STRONGMEM ORDER [SAFEFLAGS]
  # WowBox64Env.terminateNumbers ends every number with a dot (builds up to 0.4.4 do not terminate values)
  export BOX64_DYNAREC_SAFEFLAGS=${3:-1}. BOX64_DYNAREC_FASTNAN=1. BOX64_DYNAREC_FASTROUND=1. BOX64_DYNAREC_X87DOUBLE=1. \
    BOX64_DYNAREC_BIGBLOCK=3. BOX64_DYNAREC_FORWARD=512. BOX64_DYNAREC_CALLRET=0. BOX64_DYNAREC_WAIT=1. BOX64_AVX=0. \
    BOX64_MMAP32=1. BOX64_DYNAREC_ALIGNMENT=0. BOX64_DYNAREC_STRONGMEM=$1. BOX64_DYNAREC_ORDER=$2.
}

emulator_env() {
  local v
  for v in $(compgen -e | grep -E '^(FEX|BOX64)_' || true); do unset "$v"; done
  case $1 in
    fex-stab)    dll_name=fex; fexv 1 1 1 1 0 0;;
    fex-compat)  dll_name=fex; fexv 1 1 1 1 0 1;;
    fex-inter)   dll_name=fex; fexv 1 0 0 1 1 1;;                              # the default of a new container
    fex-perf)    dll_name=fex; fexv 0 0 0 0 1 1; export FEX_DYNAMICL1CACHE=1 FEX_DISABLEL2CACHE=0;;
    fex-extreme) dll_name=fex; fexv 0 0 0 0 1 1; export FEX_DYNAMICL1CACHE=1 FEX_DISABLEL2CACHE=0 FEX_SMCCHECKS=none;;
    fex-custom)  # a custom preset saved unchanged from the editor whose defaults had both caches' settings at 0
      dll_name=fex; fexv 1 0 0 1 0 1
      export FEX_MAXINST=5000 FEX_HOSTFEATURES=off FEX_SMALLTSCSCALE=1 FEX_SMCCHECKS=mtrack FEX_VOLATILEMETADATA=1 \
        FEX_MONOHACKS=1 FEX_HIDEHYPERVISORBIT=0 FEX_DISABLEL2CACHE=0 FEX_DYNAMICL1CACHE=0;;
    vn-none)     dll_name=vn045; wowbox 0 0;;       # "Performance" and, where ordering is dear, "Performance (TSO)"
    vn-loads)    dll_name=vn045; wowbox 1 1;;       # "Performance (TSO)", ordered loads
    vn-full)     dll_name=vn045; wowbox 1 0;;       # "Performance (TSO)", loads and stores
    vn-x87)      dll_name=vnx87; wowbox 0 0;;       # vn-none with wowbox64/trial/x87-truncate-first.patch
    vn-sf0)      dll_name=vn045; wowbox 0 0 0;;     # not an app setting: what keeping flags for CALL/RET costs
    stock044)    dll_name=stock044; wowbox 0 0;;    # the default of a new container ("Performance (TSO)" on 0.4.4)
    *) echo "unknown config $1" >&2; return 1;;
  esac
}
