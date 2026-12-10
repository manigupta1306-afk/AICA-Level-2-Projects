package in.capdfpro.mobile;

import java.util.ArrayList;
import java.util.List;

final class PageRange {
    static List<Integer> parse(String selection, int pageCount) {
        if (pageCount < 1) throw new IllegalArgumentException("The PDF has no pages.");
        String value = selection.trim();
        if (value.isEmpty()) value = "1-" + pageCount;
        List<Integer> pages = new ArrayList<>();
        for (String part : value.split(",", -1)) {
            String[] bounds = part.trim().split("-", -1);
            if (bounds.length > 2) throw invalid();
            int start;
            int end;
            try {
                start = Integer.parseInt(bounds[0].trim());
                end = bounds.length == 2 ? Integer.parseInt(bounds[1].trim()) : start;
            } catch (NumberFormatException error) {
                throw invalid();
            }
            if (start < 1 || end > pageCount || start > end) throw invalid();
            for (int page = start; page <= end; page++) {
                if (pages.size() >= 10000) throw new IllegalArgumentException("Select at most 10,000 pages.");
                pages.add(page - 1);
            }
        }
        return pages;
    }

    private static IllegalArgumentException invalid() {
        return new IllegalArgumentException("Enter pages within the PDF, such as 3,1-2.");
    }
}
