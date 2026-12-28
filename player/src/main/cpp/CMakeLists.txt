# Builds Media3's FFmpeg audio decoder (ffmpeg_jni.cc, copied unchanged from Media3 1.11.1) against a pinned
# FFmpeg release, so the player can decode Dolby Digital, DTS and TrueHD on a TV that has no decoder of its own.
# FFmpeg is built without --enable-gpl and with only these decoders, so the bundled code is LGPL-2.1-or-later.
cmake_minimum_required(VERSION 3.26)
project(ffmpegJNI C CXX)

include(ExternalProject)

set(CMAKE_CXX_STANDARD 11)

set(ffmpeg_version 9.1)
set(ffmpeg_sha256 1a4d394ae63d190a526cd052eb4415c156b5c5e2df37efab41a7de0b8fde2433)
set(ffmpeg_decoders ac3 eac3 dca truehd)

# Allow a pre-fetched tarball supplied via CMake cache variable or environment variable; SHA-256 is still checked.
set(FFMPEG_TARBALL "" CACHE FILEPATH "Optional local FFmpeg release tarball verified against ffmpeg_sha256")
# The second address is for when ffmpeg.org cannot be reached: Debian's snapshot archive keeps the same file. Its
# path holds the day Debian first had this release, so change it with the version. The hash above checks both.
set(ffmpeg_urls
    https://ffmpeg.org/releases/ffmpeg-${ffmpeg_version}.tar.xz
    https://snapshot.debian.org/archive/debian/20261121T023257Z/pool/main/f/ffmpeg/ffmpeg_${ffmpeg_version}.orig.tar.xz)
if(FFMPEG_TARBALL)
    set(ffmpeg_urls "${FFMPEG_TARBALL}")
elseif(DEFINED ENV{OCTAVE_FFMPEG_TARBALL} AND NOT "$ENV{OCTAVE_FFMPEG_TARBALL}" STREQUAL "")
    set(ffmpeg_urls "$ENV{OCTAVE_FFMPEG_TARBALL}")
endif()

# FFmpeg's names for the NDK's processors. x86_64 is for emulators only; its assembler would need nasm.
set(ffmpeg_target_armv7-a --arch=arm --cpu=armv7-a)
set(ffmpeg_target_aarch64 --arch=aarch64 --cpu=armv8-a)
set(ffmpeg_target_x86_64 --arch=x86_64 --cpu=x86-64 --disable-x86asm)
set(ffmpeg_target ${ffmpeg_target_${CMAKE_SYSTEM_PROCESSOR}})
if(NOT ffmpeg_target)
    message(FATAL_ERROR "No FFmpeg build for ${CMAKE_SYSTEM_PROCESSOR}")
endif()

list(TRANSFORM ffmpeg_decoders PREPEND --enable-decoder= OUTPUT_VARIABLE ffmpeg_enabled_decoders)

set(ffmpeg_prefix ${CMAKE_CURRENT_BINARY_DIR}/ffmpeg-${ffmpeg_version})
set(ffmpeg_files
    ${ffmpeg_prefix}/lib/libavcodec.a
    ${ffmpeg_prefix}/lib/libswresample.a
    ${ffmpeg_prefix}/lib/libavutil.a)

cmake_host_system_information(RESULT cores QUERY NUMBER_OF_LOGICAL_CORES)

ExternalProject_Add(ffmpeg
    URL ${ffmpeg_urls}
    URL_HASH SHA256=${ffmpeg_sha256}
    # CMake waits forever otherwise, and never tries the next address.
    INACTIVITY_TIMEOUT 60
    # One download folder per ABI and build type: a shared one races when Gradle builds them in parallel.
    DOWNLOAD_DIR ${CMAKE_CURRENT_BINARY_DIR}/ffmpeg-download
    DOWNLOAD_EXTRACT_TIMESTAMP TRUE
    PREFIX ${ffmpeg_prefix}
    CONFIGURE_COMMAND <SOURCE_DIR>/configure
        --prefix=<INSTALL_DIR>
        --enable-cross-compile
        --target-os=android
        ${ffmpeg_target}
        --cc=${CMAKE_C_COMPILER}
        --sysroot=${CMAKE_SYSROOT}
        # Hardened as the NDK hardens the code it builds itself.
        "--extra-cflags=--target=${CMAKE_C_COMPILER_TARGET} -fstack-protector-strong -D_FORTIFY_SOURCE=2"
        --extra-ldflags=--target=${CMAKE_C_COMPILER_TARGET}
        --nm=${CMAKE_NM}
        --ar=${CMAKE_AR}
        --ranlib=${CMAKE_RANLIB}
        --strip=${CMAKE_STRIP}
        --enable-static
        --disable-shared
        --enable-pic
        --disable-autodetect
        --disable-network
        --disable-doc
        --disable-programs
        --disable-everything
        --disable-avdevice
        --disable-avformat
        --disable-swscale
        --disable-avfilter
        --disable-symver
        --enable-swresample
        ${ffmpeg_enabled_decoders}
    BUILD_COMMAND make -j${cores}
    INSTALL_COMMAND make install
    # Install writes them, so the wrapper is linked again whenever FFmpeg is rebuilt.
    INSTALL_BYPRODUCTS ${ffmpeg_files}
)

add_library(ffmpegJNI SHARED ffmpeg_jni.cc)
add_dependencies(ffmpegJNI ffmpeg)
target_include_directories(ffmpegJNI PRIVATE ${ffmpeg_prefix}/include)
set_target_properties(ffmpegJNI PROPERTIES CXX_VISIBILITY_PRESET hidden VISIBILITY_INLINES_HIDDEN ON)
find_library(android_log log)
target_link_libraries(ffmpegJNI PRIVATE android ${ffmpeg_files} ${android_log})
# 16 KB pages, which NDKs before r28 do not set by themselves.
target_link_options(ffmpegJNI PRIVATE -Wl,-z,max-page-size=16384)
# Stripped here, as an app without this NDK packages it as it is.
target_link_options(ffmpegJNI PRIVATE $<$<CONFIG:Release,RelWithDebInfo>:-Wl,--strip-all>)
# Media3 needs it on arm64 from NDK 23.1 (google/ExoPlayer#9933).
if(ANDROID_ABI STREQUAL "arm64-v8a")
    target_link_options(ffmpegJNI PRIVATE -Wl,-Bsymbolic)
endif()
