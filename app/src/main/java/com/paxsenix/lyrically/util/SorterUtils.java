package com.paxsenix.lyrically.util;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;

public class SorterUtils {

	public static void sortData(ArrayList<HashMap<String, Object>> list, String key, boolean ascending) {
		if (list == null || list.size() <= 1 || key == null) return;

		final String resolvedKey = resolveNumericKey(key);

		Comparator<HashMap<String, Object>> comparator = (map1, map2) -> {
			if (map1 == null && map2 == null) return 0;
			if (map1 == null) return ascending ? -1 : 1;
			if (map2 == null) return ascending ? 1 : -1;

			Object value1 = map1.containsKey(resolvedKey) ? map1.get(resolvedKey) : map1.get(key);
			Object value2 = map2.containsKey(resolvedKey) ? map2.get(resolvedKey) : map2.get(key);

			if (value1 == null && value2 == null) return 0;
			if (value1 == null) return ascending ? -1 : 1;
			if (value2 == null) return ascending ? 1 : -1;

			int comparison;
			if (value1 instanceof Number && value2 instanceof Number) {
				comparison = Double.compare(((Number) value1).doubleValue(), ((Number) value2).doubleValue());
			} else if (value1 instanceof String && value2 instanceof String) {
				comparison = ((String) value1).compareToIgnoreCase((String) value2);
			} else {
				comparison = String.valueOf(value1).compareToIgnoreCase(String.valueOf(value2));
			}

			return ascending ? comparison : -comparison;
		};

		Collections.sort(list, comparator);
	}

	private static String resolveNumericKey(String key) {
		switch (key) {
			case "duration":
				return "durationMs";
			case "dateAdded":
				return "dateAddedLong";
			case "dateModified":
				return "dateModifiedLong";
			case "year":
				return "yearInt";
			default:
				return key;
		}
	}
}
