cmake_minimum_required(VERSION 3.22.1)
project(piano_synth CXX)

set(CMAKE_CXX_STANDARD 17)

# Oboe 通过 prefab 引入（需要 build.gradle.kts 中 prefab = true + implementation(libs.oboe)）
find_package(oboe REQUIRED CONFIG)

add_library(piano_synth SHARED
    soundfont_synth_jni.c
    audio_engine.cpp
    jni_bridge.cpp
)

target_link_libraries(piano_synth
    android
    log
    oboe::oboe
)
