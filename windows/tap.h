#pragma once
#include <stdbool.h>
typedef struct { bool held, solo; } Tap;
// A modifier is a dictation gesture only when pressed and released alone.
static bool tap_event(Tap *t, bool matches, bool down, bool modified) {
    if (!matches) { t->solo=false; return false; }
    if (down) {
        if (!t->held) { t->held=true; t->solo=!modified; }
        return false;
    }
    bool trigger=t->held && t->solo;
    *t=(Tap){0};
    return trigger;
}
