cmake_minimum_required(VERSION 3.21)
project(TelefamDesktop VERSION 1.0.0 LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_AUTOMOC ON)
set(CMAKE_AUTORCC ON)

find_package(Qt6 REQUIRED COMPONENTS Quick QuickControls2 Gui Network)

set(TELEFAM_BUILD_JNI OFF CACHE BOOL "" FORCE)
set(TELEFAM_BUILD_TESTS OFF CACHE BOOL "" FORCE)
add_subdirectory(${CMAKE_CURRENT_SOURCE_DIR}/../core ${CMAKE_CURRENT_BINARY_DIR}/core)

qt_add_executable(TelefamDesktop
    src/main.cpp
    src/SecurityBridge.hpp
    src/SecurityBridge.cpp
)

qt_add_qml_module(TelefamDesktop
    URI Telefam.Desktop
    VERSION 1.0
    QML_FILES
        qml/TelefamTheme.qml
        qml/TelefamLiveMotionCover.qml
        qml/TelefamAuthView.qml
        qml/TelefamHomeView.qml
        qml/TelefamOwnerProfileView.qml
        qml/TelefamContactsView.qml
        qml/TelefamUserProfileView.qml
        qml/TelefamConnectionsView.qml
        qml/TelefamChatsView.qml
        qml/TelefamConversationView.qml
        qml/TelefamDesktopApp.qml
    RESOURCES
        resources/telefam_icon.svg
)

target_link_libraries(TelefamDesktop PRIVATE
    Qt6::Quick
    Qt6::QuickControls2
    Qt6::Gui
    Qt6::Network
    telefam_core
)
