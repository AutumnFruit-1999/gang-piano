cmake_minimum_required(VERSION 3.22.1)
project(piano_synth)

add_library(piano_synth SHARED
    soundfont_synth_jni.c
)

target_link_libraries(piano_synth
    android
    log
)
