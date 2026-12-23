cmake_minimum_required(VERSION 3.22)
project(twoviews C)

add_library(twoviews SHARED two_views.c)
target_link_libraries(twoviews PRIVATE EGL GLESv2 dl)
target_link_options(twoviews PRIVATE "-Wl,-z,max-page-size=16384")
