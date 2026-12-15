cmake_minimum_required(VERSION 3.22.1)
project(piano_synth CXX)

set(CMAKE_CXX_STANDARD 17)

# Oboe 通过 prefab 引入（需要 build.gradle.kts 中 prefab = true + implementation(libs.oboe)）
find_package(oboe REQUIRED CONFIG)

# FluidSynth v2.6.4 官方 Android 预编译包
# 来源: https://github.com/FluidSynth/fluidsynth/releases/tag/v2.6.4
# 文件: fluidsynth-v2.6.4-android24.zip
# SHA-256: cad75bcb19fc0d4f8cf3cf64401496e4486ae78730ae2bc48ce6e1115f1ed127
# 升级需重跑真机验证（PLAN-B3 任务 10）
#
# 注意：预编译包自带 liboboe.so，但我们使用 prefab 的 oboe::oboe (1.11.2)，
# 因此 jniLibs 中排除了 FluidSynth 自带的 liboboe.so。
# 我们不使用 FluidSynth 的音频驱动（不调 new_fluid_audio_driver），
# 只调 fluid_synth_write_float() 在 Oboe 回调中合成音频。
add_library(fluidsynth SHARED IMPORTED)
set_target_properties(fluidsynth PROPERTIES
    IMPORTED_LOCATION ${CMAKE_SOURCE_DIR}/../jniLibs/${ANDROID_ABI}/libfluidsynth.so
    INTERFACE_INCLUDE_DIRECTORIES ${CMAKE_SOURCE_DIR}/fluidsynth-prebuilt/include
)

add_library(piano_synth SHARED
    audio_engine.cpp
    modal_synth.cpp
    jni_bridge.cpp
)

target_link_libraries(piano_synth
    android
    log
    oboe::oboe
    fluidsynth
)
