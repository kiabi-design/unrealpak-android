# Готовит открытый распаковщик ooz (GPLv3) к сборке под Android
import pathlib
d=pathlib.Path('ooz')
(d/'stdafx.h').write_text('''#pragma once
#include <stdio.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <assert.h>
#ifdef __aarch64__
#include "sse2neon.h"
#else
#include <immintrin.h>
#endif
typedef uint8_t byte, uint8; typedef uint16_t uint16; typedef int16_t int16;
typedef uint32_t uint32, uint; typedef int32_t int32;
typedef unsigned long long uint64; typedef long long int64;
#define __forceinline inline __attribute__((always_inline))
#define _byteswap_ushort __builtin_bswap16
#define _byteswap_ulong __builtin_bswap32
#define _byteswap_uint64 __builtin_bswap64
#define _rotl(x,n) (((uint32)(x)<<((n)&31))|((uint32)(x)>>((32-(n))&31)))
static inline unsigned char _BitScanForward(unsigned long *i, uint32 m){if(!m)return 0;*i=__builtin_ctz(m);return 1;}
static inline unsigned char _BitScanReverse(unsigned long *i, uint32 m){if(!m)return 0;*i=31-__builtin_clz(m);return 1;}
''')
k=(d/'kraken.cpp').read_text(errors='ignore')
k=k[:k.index('typedef int WINAPI OodLZ_CompressFunc')]
k+='''
#define API extern "C" __attribute__((visibility("default")))
API long OodleLZ_Decompress(const byte *src, size_t n, byte *dst, size_t len) {
  byte *in=(byte*)calloc(n+64,1), *out=(byte*)malloc(len+64); long r=0;
  if(in&&out){ memcpy(in,src,n); if(Kraken_Decompress(in,n,out,len)==(int)len){memcpy(dst,out,len); r=len;} }
  free(in); free(out); return r;
}
API long OodleLZ_Compress() { return -1; }  // сжатие не поддерживается
API size_t OodleLZ_GetCompressedBufferSizeNeeded(int, size_t n) { return n + n/8 + 1024; }
API void OodleCore_Plugins_SetPrintf(void*) {}
'''
(d/'kraken.cpp').write_text(k)
