cmake_minimum_required(VERSION 3.22.1)
project(origami_alignment LANGUAGES CXX)

if(NOT ORIGAMI_ALIGNMENT)
    return()
endif()

add_library(origami_alignment SHARED
    vocalsep/neri_vocalsep_fft.cpp
    lyricalign/neri_lyricalign_ctc.cpp
    lyricalign/neri_lyricalign_jni.cpp
    lyricalign/neri_lyricalign_mel.cpp
    lyricalign/neri_lyricalign_pron.cpp
    lyricalign/neri_lyricalign_resampler.cpp
    lyricalign/neri_lyricalign_session.cpp
    lyricalign/neri_lyricalign_song.cpp
    lyricalign/neri_lyricalign_words.cpp
)
target_include_directories(origami_alignment PRIVATE "${CMAKE_CURRENT_SOURCE_DIR}")
target_compile_features(origami_alignment PRIVATE cxx_std_17)
target_compile_options(origami_alignment PRIVATE -O3 -fno-math-errno -fno-trapping-math -fvisibility=hidden -fvisibility-inlines-hidden)
