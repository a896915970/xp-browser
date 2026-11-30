package com.xpbrowser.app.model;

public class SiteEntry {
    public long id;
    public String url;
    public String title;
    public long timestamp;
    public boolean desktop;

    public SiteEntry(long id, String url, String title, long timestamp) {
        this.id = id;
        this.url = url;
        this.title = title;
        this.timestamp = timestamp;
    }
}
