package vn.shimakaze.azurpromiliavi;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Per-package YooAsset content_build inspector and diff summarizer.
 */
final class ManifestInspector {

    static final String[] KNOWN_PACKAGES = {
            "raw_base_package",
            "raw_streaming_package",
            "default_package",
            "static_package"
    };

    private ManifestInspector() {
    }

    static Map<String, String> parseContentBuildMap(JSONObject obj) {
        Map<String, String> map = new LinkedHashMap<>();
        if (obj == null) return map;
        Iterator<String> keys = obj.keys();
        while (keys.hasNext()) {
            String k = keys.next();
            String v = obj.optString(k, "").trim();
            if (!v.isEmpty()) {
                map.put(k, v);
            }
        }
        return map;
    }

    static String summarizeDiff(Map<String, String> live, Map<String, String> remote) {
        if (live == null || live.isEmpty()) {
            return "Chưa đọc được manifest package nào trong .res/.";
        }
        StringBuilder sb = new StringBuilder();
        List<String> changed = new ArrayList<>();
        for (String pkg : KNOWN_PACKAGES) {
            String lv = live.get(pkg);
            String rv = remote != null ? remote.get(pkg) : null;
            if ((lv == null || lv.isEmpty()) && (rv == null || rv.isEmpty())) continue;
            if (sb.length() > 0) sb.append(", ");
            sb.append(pkg.replace("_package", "")).append(": ").append(lv != null && !lv.isEmpty() ? lv : "-");
            if (rv != null && !rv.isEmpty() && lv != null && !lv.isEmpty() && !lv.equals(rv)) {
                sb.append(" (gói ").append(rv).append(")");
                changed.add(pkg);
            }
        }
        if (changed.size() == 1 && "default_package".equals(changed.get(0))) {
            sb.append(" -> Chỉ default_package đổi (giữ nguyên Việt hóa, kiểm tra Uncensored)");
        }
        return sb.toString();
    }
}
