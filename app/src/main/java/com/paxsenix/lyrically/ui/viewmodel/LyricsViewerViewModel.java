package com.paxsenix.lyrically.ui.viewmodel;

import androidx.lifecycle.ViewModel;

public class LyricsViewerViewModel extends ViewModel {

	public String title = "";
	public String artist = "";
	public String type = "";
	public String lyrics = "";
	public String ttmlLyrics = "";
	public String appleJson = "";
	public String sourceLabel = "";
	public Boolean showPronunciationOverride = null;
	public Boolean showTranslationOverride = null;

	public boolean matches(String t, String a) {
		if (!hasPayload()) return false;
		String safeT = t != null ? t : "";
		String safeA = a != null ? a : "";
		return safeT.equals(title) && safeA.equals(artist);
	}

	public boolean hasPayload() {
		return (appleJson != null && !appleJson.trim().isEmpty())
				|| (ttmlLyrics != null && !ttmlLyrics.trim().isEmpty())
				|| (lyrics != null && !lyrics.trim().isEmpty());
	}

	public void setPayload(String title, String artist, String type, String lyrics, String ttmlLyrics, String appleJson, String sourceLabel) {
		this.title = title != null ? title : "";
		this.artist = artist != null ? artist : "";
		this.type = type != null ? type : "";
		this.lyrics = lyrics != null ? lyrics : "";
		this.ttmlLyrics = ttmlLyrics != null ? ttmlLyrics : "";
		this.appleJson = appleJson != null ? appleJson : "";
		this.sourceLabel = sourceLabel != null ? sourceLabel : "";
	}

	public void clear() {
		title = "";
		artist = "";
		type = "";
		lyrics = "";
		ttmlLyrics = "";
		appleJson = "";
		sourceLabel = "";
	}
}
