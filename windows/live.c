#define UNICODE
#include <windows.h>
#include <wchar.h>
// Owned by the same thread that receives WM_HOTKEY. A passive show never
// steals focus; clicking the edit control deliberately activates the panel.
static HWND panel,edit,status,done,copy;
static RECT work;
static HFONT font;
static int width,action;
static BOOL rendering,changed;
#define API __declspec(dllexport)
static void resize(void) {
    int lines=(int)SendMessageW(edit,EM_GETLINECOUNT,0,0);
    int maximum=(work.bottom-work.top)*2/3;
    int h=min(maximum,max(118,84+lines*27));
    SetWindowPos(panel,HWND_TOPMOST,(work.left+work.right-width)/2,work.bottom-h-20,width,h,SWP_NOACTIVATE);
    MoveWindow(edit,12,43,width-26,h-55,TRUE);
}
static LRESULT CALLBACK proc(HWND h,UINT msg,WPARAM wp,LPARAM lp) {
    if (msg==WM_CLOSE) { action=3; return 0; }
    if (msg==WM_COMMAND) {
        if ((HWND)lp==edit && HIWORD(wp)==EN_CHANGE && !rendering) { changed=TRUE; resize(); }
        if (HIWORD(wp)==BN_CLICKED && LOWORD(wp)>=1 && LOWORD(wp)<=3) action=LOWORD(wp);
    }
    return DefWindowProcW(h,msg,wp,lp);
}
static HWND child(const wchar_t *cls,const wchar_t *title,DWORD style,int id,int x,int y,int w,int h) {
    HWND c=CreateWindowExW(0,cls,title,WS_VISIBLE|WS_CHILD|style,x,y,w,h,panel,(HMENU)(INT_PTR)id,GetModuleHandleW(NULL),NULL);
    SendMessageW(c,WM_SETFONT,(WPARAM)GetStockObject(DEFAULT_GUI_FONT),TRUE);
    return c;
}
API HWND live_start(HWND origin,const wchar_t *label) {
    MONITORINFO mon={.cbSize=sizeof(mon)};
    if (!GetMonitorInfoW(MonitorFromWindow(origin,MONITOR_DEFAULTTOPRIMARY),&mon)) return NULL;
    work=mon.rcWork; width=min(770,work.right-work.left-32);
    if (!panel) {
        WNDCLASSW cls={0}; cls.hInstance=GetModuleHandleW(NULL); cls.lpfnWndProc=proc;
        cls.lpszClassName=L"FnSquaredLive"; cls.hbrBackground=(HBRUSH)(COLOR_WINDOW+1);cls.hCursor=LoadCursorW(NULL,IDC_ARROW);
        if (!RegisterClassW(&cls)) return NULL;
        panel=CreateWindowExW(WS_EX_TOOLWINDOW|WS_EX_TOPMOST,cls.lpszClassName,L"Fn²",WS_POPUP|WS_BORDER,0,0,width,120,NULL,NULL,cls.hInstance,NULL);
        if (!panel) return NULL;
        status=child(L"STATIC",L"",SS_CENTERIMAGE,0,12,6,width-292,30);
        done=child(L"BUTTON",L"Вставить",BS_PUSHBUTTON,1,width-264,6,104,30);
        copy=child(L"BUTTON",L"Копировать",BS_PUSHBUTTON,2,width-154,6,102,30);
        child(L"BUTTON",L"×",BS_PUSHBUTTON,3,width-46,6,36,30);
        edit=child(L"EDIT",L"",ES_LEFT|ES_MULTILINE|ES_WANTRETURN|ES_AUTOVSCROLL|WS_VSCROLL,4,12,43,width-26,65);
        font=CreateFontW(-20,0,0,0,FW_NORMAL,0,0,0,DEFAULT_CHARSET,0,0,CLEARTYPE_QUALITY,0,L"Segoe UI");
        SendMessageW(edit,WM_SETFONT,(WPARAM)font,TRUE); SendMessageW(edit,EM_SETLIMITTEXT,200000,0);
    }
    if (!edit || !done || !copy || !status) return NULL;
    SetWindowTextW(status,label); SetWindowTextW(edit,L""); action=0; changed=FALSE;
    resize();ShowWindow(panel,SW_SHOWNOACTIVATE);return panel;
}
API int live_poll(void) {
    MSG m;
    if (panel) while(PeekMessageW(&m,panel,0,0,PM_REMOVE)) {
        if(m.message==WM_KEYDOWN && m.wParam==VK_ESCAPE) {action=3;continue;}
        if(m.message==WM_KEYDOWN && m.wParam=='A' && (GetKeyState(VK_CONTROL)&0x8000)) {SendMessageW(edit,EM_SETSEL,0,-1);continue;}
        TranslateMessage(&m);DispatchMessageW(&m);
    }
    int result=action;action=0;return result;
}
API int live_read(wchar_t *buf,int capacity) {
    if(!changed) return 0;
    GetWindowTextW(edit,buf,capacity);changed=FALSE;return 1;
}
API void live_show(const wchar_t *text,const wchar_t *label) {
    if(label) SetWindowTextW(status,label);
    if(!text) return;
    DWORD start=0,end=0;SendMessageW(edit,EM_GETSEL,(WPARAM)&start,(LPARAM)&end);
    BOOL follow=GetForegroundWindow()!=panel || (start==end && end==(DWORD)GetWindowTextLengthW(edit));
    int top=(int)SendMessageW(edit,EM_GETFIRSTVISIBLELINE,0,0);
    rendering=TRUE; SetWindowTextW(edit,text); rendering=FALSE; resize();
    if(follow) { SendMessageW(edit,EM_SETSEL,-1,-1);int n=GetWindowTextLengthW(edit);SendMessageW(edit,EM_SETSEL,n,n);SendMessageW(edit,EM_SCROLLCARET,0,0); }
    else {SendMessageW(edit,EM_SETSEL,start,end); SendMessageW(edit,EM_LINESCROLL,0,top-SendMessageW(edit,EM_GETFIRSTVISIBLELINE,0,0));}
}
API void live_hide(void) { ShowWindow(panel,SW_HIDE);SetWindowTextW(edit,L"");changed=FALSE; }
