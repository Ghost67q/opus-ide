cmake_minimum_required(VERSION 3.22)
project(native C CXX)

add_library(native SHARED
    native-lib.{{ext}})

find_library(log-lib log)
target_link_libraries(native ${log-lib})
