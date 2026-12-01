package com.eyecontrol;
import android.accessibilityservice.AccessibilityService;import android.accessibilityservice.GestureDescription;import android.graphics.Path;import android.view.accessibility.AccessibilityEvent;
public class EyeService extends AccessibilityService {
 public void onAccessibilityEvent(AccessibilityEvent e){} public void onInterrupt(){}
 public boolean swipe(float x,float y,float endY){Path p=new Path();p.moveTo(x,y);p.lineTo(x,endY);return dispatchGesture(new GestureDescription.Builder().addStroke(new GestureDescription.StrokeDescription(p,0,350)).build(),null,null);}
 public boolean tap(float x,float y){Path p=new Path();p.moveTo(x,y);return dispatchGesture(new GestureDescription.Builder().addStroke(new GestureDescription.StrokeDescription(p,0,60)).build(),null,null);}
}