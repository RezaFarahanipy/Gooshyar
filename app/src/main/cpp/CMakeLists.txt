cmake_minimum_required(VERSION 3.22)
project(gooshyar C)
add_library(tinyasr STATIC IMPORTED)
set_target_properties(tinyasr PROPERTIES IMPORTED_LOCATION
  ${CMAKE_SOURCE_DIR}/../jniLibs/${ANDROID_ABI}/libtinyasr.a)
add_library(gooshyar SHARED jni.c)
target_link_libraries(gooshyar tinyasr m dl log)
