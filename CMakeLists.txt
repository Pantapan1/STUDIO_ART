cmake_minimum_required(VERSION 3.18.1)
project("livecanvas")

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

add_library(livecanvas SHARED
    livecanvas_native.cpp
)

find_library(log-lib log)
find_library(z-lib z)

target_link_libraries(livecanvas
    ${log-lib}
    ${z-lib}
)
