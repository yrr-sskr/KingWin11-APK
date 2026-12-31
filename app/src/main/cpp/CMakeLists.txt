cmake_minimum_required(VERSION 3.22.1)
project("win11core")

add_library(
        win11core
        SHARED
        pe_loader.cpp
)

find_library(log-lib log)

target_link_libraries(
        win11core
        ${log-lib}
)
