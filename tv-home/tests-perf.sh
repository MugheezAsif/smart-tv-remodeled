#!/bin/bash
# usage: perf.sh [extra am args]  -> median frame phases while moving along the dock
A(){ adb -s 192.168.0.103:5555 "$@"; }
A shell input keyevent KEYCODE_HOME; sleep 0.5
A shell am start -a android.intent.action.MAIN -c android.intent.category.HOME -n com.custom.home/.HomeActivity --ez perf true "$@" >/dev/null
sleep 6
A shell dumpsys gfxinfo com.custom.home reset >/dev/null
for i in 1 2 3 4 5; do A shell input keyevent KEYCODE_DPAD_RIGHT; sleep 0.4; done
for i in 1 2 3 4 5; do A shell input keyevent KEYCODE_DPAD_LEFT; sleep 0.4; done
A shell dumpsys gfxinfo com.custom.home framestats | python3 -c '
import sys,statistics as st
t=sys.stdin.read().split("---PROFILEDATA---")[1].strip().splitlines()
h=t[0].rstrip(",").split(",")
r=[dict(zip(h,map(int,l.rstrip(",").split(",")))) for l in t[1:] if l and l[0].isdigit()]
r=[x for x in r if x["Flags"]==0]
m=lambda f: round(st.median([f(x) for x in r]),1)
import subprocess; print("frames",len(r),"issue",m(lambda x:(x["SwapBuffers"]-x["IssueDrawCommandsStart"])/1e6),"total",m(lambda x:(x["FrameCompleted"]-x["IntendedVsync"])/1e6),
 "under8ms%",round(100*sum(1 for x in r if (x["FrameCompleted"]-x["IntendedVsync"])<8.4e6)/len(r)))'
A shell dumpsys gfxinfo com.custom.home | grep -E '^Janky frames:|Missed Vsync' | tr '\n' ' '; echo
