package com.wedio.app;

/** Satu Shorts dari hasil pencarian YouTube (NewPipeExtractor). */
final class ShortItem {
    final String id;        // ID video YouTube, 11 karakter
    final String title;
    final String author;
    final long durationSec;
    final String thumbUrl;

    ShortItem(String id, String title, String author, long durationSec, String thumbUrl) {
        this.id = id;
        this.title = title == null ? "" : title;
        this.author = author == null || author.isEmpty() ? "YouTube" : author;
        this.durationSec = durationSec;
        this.thumbUrl = thumbUrl == null ? "" : thumbUrl;
    }

    String watchUrl() {
        return "https://www.youtube.com/shorts/" + id;
    }
}
