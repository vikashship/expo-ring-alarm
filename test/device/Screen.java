import android.app.UiAutomation;
import android.graphics.Rect;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Prints what is on the screen, for run.mjs. Android's own `uiautomator dump` first waits for a
 * second without any change, and the ring's timer changes every second.
 */
public class Screen {
  public static void main(String[] args) throws Exception {
    Class<?> type = Class.forName("com.android.uiautomator.core.UiAutomationShellWrapper");
    Object shell = type.getConstructor().newInstance();
    type.getMethod("connect").invoke(shell);
    UiAutomation screen = (UiAutomation) type.getMethod("getUiAutomation").invoke(shell);
    android.accessibilityservice.AccessibilityServiceInfo info = screen.getServiceInfo();
    info.flags |= android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS;
    screen.setServiceInfo(info);
    JSONArray all = new JSONArray();
    for (int i = 0; i < 20 && all.length() == 0; i++) {
      Thread.sleep(50);
      for (AccessibilityWindowInfo window : screen.getWindows()) add(window.getRoot(), all);
    }
    System.out.println(all);
    type.getMethod("disconnect").invoke(shell);
    System.exit(0);
  }

  private static void add(AccessibilityNodeInfo node, JSONArray all) throws Exception {
    if (node == null || !node.isVisibleToUser()) return;
    Rect at = new Rect();
    node.getBoundsInScreen(at);
    CharSequence text = node.getText() == null || node.getText().length() == 0 ? node.getContentDescription() : node.getText();
    if (text != null && text.length() > 0) {
      all.put(new JSONObject().put("text", text.toString()).put("app", String.valueOf(node.getPackageName()))
        .put("clickable", node.isClickable()).put("enabled", node.isEnabled())
        .put("x", at.centerX()).put("y", at.centerY()).put("left", at.left));
    }
    for (int i = 0; i < node.getChildCount(); i++) add(node.getChild(i), all);
  }
}
