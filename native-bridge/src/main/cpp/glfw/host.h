// What the Android (or test) side does to the GLFW layer. Safe to call from any thread.
#pragma once

extern "C" {

// window is an ANativeWindow*, or null when the surface goes away.
void mclSetSurface(void* window, int width, int height);
// Key and button codes are GLFW's.
void mclKey(int key, int down);
void mclText(unsigned int codepoint);
void mclMouseButton(int button, int down);
void mclCursorPos(double x, double y);    // pointer position, for menus
void mclCursorDelta(double dx, double dy);  // relative movement, for looking around
void mclScroll(double dx, double dy);
void mclRequestClose(void);
// True while the game has captured the cursor (in world, not in a menu).
int mclCursorGrabbed(void);
// Buffer swaps so far.
int mclFrameCount(void);
// Draws with the GLFW API until Escape or close. Returns 0 on success.
int mclSelfTest(void);

}
