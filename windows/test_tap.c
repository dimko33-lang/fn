#include <assert.h>
#include "tap.h"
int main(void) {
    Tap t={0};
    assert(!tap_event(&t,true,true,false));
    assert(!tap_event(&t,true,true,false)); // auto-repeat
    assert(tap_event(&t,true,false,false));
    assert(!tap_event(&t,true,false,false));
    assert(!tap_event(&t,true,true,false));
    assert(!tap_event(&t,false,true,false)); // C pressed while Ctrl held
    assert(!tap_event(&t,false,false,false));
    assert(!tap_event(&t,true,false,false));
    assert(!tap_event(&t,true,true,true)); // Shift already held
    assert(!tap_event(&t,true,false,false));
}
