cmake_minimum_required(VERSION 3.22.1)
project("akuma_perf" LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

add_library(akuma_perf SHARED akuma_perf.cpp)

target_compile_options(akuma_perf PRIVATE
    -Wall
    -Wextra
    -fvisibility=hidden
    -fstack-protector-strong
    -D_FORTIFY_SOURCE=2
    -O2
)

# 16 KB ELF page alignment required for Android 15+
target_link_options(akuma_perf PRIVATE
    -Wl,-z,max-page-size=16384
    -Wl,-z,relro
    -Wl,-z,now
)

find_library(log-lib log)
target_link_libraries(akuma_perf ${log-lib})
