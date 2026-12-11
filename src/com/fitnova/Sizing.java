package com.fitnova;

import com.google.gson.JsonObject;
import java.sql.*;
import java.util.*;

/** Size-chart matching, the demo measurement estimator, and size-chart validation. */
final class Sizing {
    private Sizing() {}

    /** Fit calibration learned from shopper feedback (set by the active fit model, see TechApi). Positive = shoppers found sizes too tight. */
    static volatile double calibrationCm = 0;

    record Row(String label, double bust, double waist, double hips) {}
    record Rank(Row row, double score, double db, double dw, double dh) {}

    // ------------------------------------------------------------------ charts
    /** The current (active version) chart of a product, smallest size first. */
    static List<Row> chart(Connection c, long productId) throws SQLException {
        List<Row> out = new ArrayList<>();
        try (PreparedStatement p = c.prepareStatement(
                "SELECT z.size_label,z.bust_cm,z.waist_cm,z.hips_cm FROM size_chart z JOIN products p ON p.id=z.product_id AND z.version=p.chart_version WHERE z.product_id=? ORDER BY z.bust_cm,z.waist_cm,z.id")) {
            p.setLong(1, productId);
            try (ResultSet r = p.executeQuery()) {
                while (r.next()) out.add(new Row(r.getString(1), r.getDouble(2), r.getDouble(3), r.getDouble(4)));
            }
        }
        return out;
    }

    /** Rank every size by how closely the chart row matches the shopper. "Relaxed" adds 4 cm of ease, plus the active fit calibration. */
    static List<Rank> rank(List<Row> rows, double bust, double waist, double hips, boolean loose) {
        double ease = (loose ? 4 : 0) + calibrationCm;
        List<Rank> out = new ArrayList<>();
        for (Row r : rows) {
            double db = bust + ease - r.bust(), dw = waist + ease - r.waist(), dh = hips + ease - r.hips();
            out.add(new Rank(r, Math.abs(db) + Math.abs(dw) + Math.abs(dh), db, dw, dh));
        }
        out.sort(Comparator.comparingDouble(Rank::score));
        return out;
    }

    static double round1(double v) { return Math.round(v * 10.0) / 10.0; }

    /** Builds the response for one product. */
    static Map<String, Object> recommend(List<Row> rows, double bust, double waist, double hips, boolean loose) {
        List<Rank> ranked = rank(rows, bust, waist, hips, loose);
        Rank best = ranked.get(0);
        Rank second = ranked.size() > 1 ? ranked.get(1) : null;
        boolean between = second != null && (second.score() - best.score()) <= 4.0;
        List<String> order = new ArrayList<>();
        for (Row r : rows) order.add(r.label());
        String alt = between ? second.row().label() : null;
        String range = best.row().label();
        if (alt != null) {
            int a = order.indexOf(best.row().label()), b = order.indexOf(alt);
            range = order.get(Math.min(a, b)) + " – " + order.get(Math.max(a, b));
        }
        double match = Math.max(35, Math.min(99, 100 - (best.score() / 3.0) * 4.0));
        Map<String, Object> diffs = new LinkedHashMap<>();
        diffs.put("bust", round1(bust - best.row().bust()));
        diffs.put("waist", round1(waist - best.row().waist()));
        diffs.put("hips", round1(hips - best.row().hips()));
        Map<String, Object> chartRow = new LinkedHashMap<>();
        chartRow.put("bust", best.row().bust()); chartRow.put("waist", best.row().waist()); chartRow.put("hips", best.row().hips());
        String note = "Closest chart row is " + best.row().label() + ", with a total difference of " + String.format(Locale.US, "%.1f cm", best.score()) + ".";
        if (alt != null) note += " You sit between " + range.replace(" – ", " and ") + ": choose the larger for a relaxed fit, the smaller for a closer one.";
        if (match < 70) note += " The match is loose, so a tailor check is a good idea.";
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("size", best.row().label());
        out.put("altSize", alt);
        out.put("range", range);
        out.put("matchPct", round1(match));
        out.put("score", best.score());
        out.put("explanation", "Measurement difference total: " + String.format(Locale.US, "%.1f cm", best.score()));
        out.put("note", note);
        out.put("diffs", diffs);
        out.put("chartRow", chartRow);
        out.put("method", calibrationCm == 0 ? "Custom Java size-chart matching" : "Custom Java size-chart matching with a " + String.format(Locale.US, "%+.1f cm", calibrationCm) + " fit calibration learned from shopper feedback");
        return out;
    }

    // --------------------------------------------------------------- estimator
    /**
     * Demo estimator: body proportions from height and build, with a confidence that depends on the
     * on-device photo quality check. It is intentionally simple and clearly labelled as not a trained ML model.
     */
    static Map<String, Object> estimate(double height, String audience, String build, Double photoQuality, boolean looseClothes) {
        if (height < 120 || height > 220) throw new ApiException(400, "Enter a height between 120 and 220 cm.");
        boolean men = "men".equalsIgnoreCase(audience);
        String b = build == null ? "average" : build.toLowerCase(Locale.ROOT);
        double fChest = b.equals("slim") ? .93 : b.equals("broad") ? 1.09 : 1.0;
        double fWaist = b.equals("slim") ? .90 : b.equals("broad") ? 1.14 : 1.0;
        double fHips = b.equals("slim") ? .94 : b.equals("broad") ? 1.08 : 1.0;
        double bust = height * (men ? .56 : .535) * fChest;
        double waist = height * (men ? .47 : .44) * fWaist;
        double hips = height * (men ? .565 : .58) * fHips;
        boolean usedPhoto = photoQuality != null;
        double conf = usedPhoto ? .52 + .30 * Math.max(0, Math.min(1, photoQuality)) : .50;
        if (looseClothes) conf -= .10;
        conf = Math.max(.35, Math.min(.88, conf));
        int margin = (int) Math.round(2 + (1 - conf) * 10);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("bustCm", round1(bust)); out.put("waistCm", round1(waist)); out.put("hipsCm", round1(hips));
        out.put("confidencePct", Math.round(conf * 100));
        out.put("marginCm", margin);
        out.put("usedPhoto", usedPhoto);
        out.put("advice", conf < .60
                ? "Confidence is low, so FitNova shows a size range. Check your tape-measure numbers or ask a tailor."
                : "Check these numbers and correct any that look off before calculating your size.");
        out.put("method", "Demo estimator: height and build proportions plus an on-device photo quality check. Not a trained ML model.");
        return out;
    }

    /**
     * Estimate with optional on-device pose measurements. The browser sends bust, waist and hips (cm) measured from the
     * photo by MediaPipe Pose plus a 0..1 quality score. They are checked against the height/build prior and blended with it.
     */
    static Map<String, Object> estimate(double height, String audience, String build, Double photoQuality, boolean loose, JsonObject photo) {
        Map<String, Object> out = estimate(height, audience, build, photoQuality, loose);
        if (photo == null || !photo.has("bustCm") || !photo.has("waistCm") || !photo.has("hipsCm")) return out;
        double[] prior = {(Double) out.get("bustCm"), (Double) out.get("waistCm"), (Double) out.get("hipsCm")};
        double[] raw = {photo.get("bustCm").getAsDouble(), photo.get("waistCm").getAsDouble(), photo.get("hipsCm").getAsDouble()};
        double q = photo.has("quality") && !photo.get("quality").isJsonNull() ? Math.max(0, Math.min(1, photo.get("quality").getAsDouble())) : 0.4;
        boolean side = photo.has("usedSide") && photo.get("usedSide").getAsBoolean();
        List<String> notes = new ArrayList<>();
        if (photo.has("flags") && photo.get("flags").isJsonArray()) photo.getAsJsonArray("flags").forEach(f -> { if (notes.size() < 4) notes.add(f.getAsString()); });
        double w = 0.35 + 0.40 * q;                                   // how much the photo counts: 35% to 75%
        boolean odd = false;
        for (int i = 0; i < 3; i++) if (!(raw[i] >= prior[i] * 0.70 && raw[i] <= prior[i] * 1.35)) odd = true;
        if (odd) { w = 0.15; notes.add("The photo numbers were far from what your height and build suggest, so they counted for less. Please check the numbers."); }
        double[] mix = new double[3];
        for (int i = 0; i < 3; i++) mix[i] = prior[i] + w * (Math.max(prior[i] * 0.70, Math.min(prior[i] * 1.35, raw[i])) - prior[i]);
        double conf = Math.min(0.90, 0.50 + 0.30 * q + (side ? 0.06 : 0)) - (odd ? 0.15 : 0) - (loose ? 0.10 : 0);
        conf = Math.max(0.35, conf);
        Map<String, Object> from = new LinkedHashMap<>();
        from.put("bustCm", round1(raw[0])); from.put("waistCm", round1(raw[1])); from.put("hipsCm", round1(raw[2]));
        out.put("bustCm", round1(mix[0])); out.put("waistCm", round1(mix[1])); out.put("hipsCm", round1(mix[2]));
        out.put("confidencePct", Math.round(conf * 100));
        out.put("marginCm", (int) Math.round(2 + (1 - conf) * 10));
        out.put("usedPhoto", true); out.put("photoUsed", true); out.put("usedSide", side);
        out.put("photoWeight", Math.round(w * 100) / 100.0);
        out.put("fromPhoto", from); out.put("notes", notes);
        out.put("advice", conf < .60 ? "Confidence is low, so FitNova shows a size range. Check your tape-measure numbers or ask a tailor."
                : "Check these numbers and correct any that look off before calculating your size.");
        out.put("method", "On-device pose model (Google MediaPipe Pose, pretrained) measures body outline from the photo; blended with a height and build estimate. Not trained by FitNova.");
        return out;
    }

    // ------------------------------------------------------ chart upload validation
    /** Parses lines such as "M,92,76,100" (comma, tab or semicolon separated). */
    static List<Row> parseRows(String text) {
        List<Row> rows = new ArrayList<>();
        List<String> errors = new ArrayList<>();
        int n = 0;
        for (String raw : text.split("\\R")) {
            n++;
            String line = raw.trim();
            if (line.isEmpty()) continue;
            String[] f = line.split("[,;\\t]+");
            if (f.length != 4) { errors.add("Line " + n + ": expected 4 values (size, bust, waist, hips)."); continue; }
            try {
                rows.add(new Row(f[0].trim(), Double.parseDouble(f[1].trim()), Double.parseDouble(f[2].trim()), Double.parseDouble(f[3].trim())));
            } catch (NumberFormatException e) {
                if (rows.isEmpty() && errors.isEmpty()) continue; // a header line such as "size,bust,waist,hips"
                errors.add("Line " + n + ": bust, waist and hips must be numbers.");
            }
        }
        if (!errors.isEmpty()) throw new ApiException(400, "The size chart could not be read.", errors);
        return rows;
    }

    /** Rejects charts with gaps, overlaps, duplicates or out-of-range values (deck: "rejected on upload by the validator"). */
    static void validate(List<Row> rows) {
        List<String> e = new ArrayList<>();
        if (rows.size() < 2) e.add("Add at least 2 sizes.");
        if (rows.size() > 12) e.add("A chart can have at most 12 sizes.");
        Set<String> seen = new HashSet<>();
        for (Row r : rows) {
            if (r.label().isEmpty() || r.label().length() > 20) e.add("Size label \"" + r.label() + "\" must be 1 to 20 characters.");
            if (!seen.add(r.label().toLowerCase(Locale.ROOT))) e.add("Duplicate size label: " + r.label() + ".");
            for (double v : new double[]{r.bust(), r.waist(), r.hips()})
                if (v < 40 || v > 200) { e.add("Size " + r.label() + ": values must be between 40 and 200 cm."); break; }
        }
        for (int i = 1; i < rows.size(); i++) {
            Row a = rows.get(i - 1), b = rows.get(i);
            String pair = a.label() + " to " + b.label();
            if (b.bust() <= a.bust() || b.waist() < a.waist() || b.hips() < a.hips())
                e.add(pair + ": sizes must grow from smallest to largest (overlap or wrong order).");
            else if (b.bust() - a.bust() < 2)
                e.add(pair + ": bust differs by less than 2 cm (overlap).");
            if (b.bust() - a.bust() > 12 || b.waist() - a.waist() > 12 || b.hips() - a.hips() > 12)
                e.add(pair + ": a step larger than 12 cm leaves a gap in the chart.");
        }
        if (!e.isEmpty()) throw new ApiException(400, "The size chart was rejected.", e);
    }
}
