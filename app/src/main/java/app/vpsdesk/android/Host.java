package app.vpsdesk.android;

final class Host {
    private final String veid;
    private final String name;
    private final String apiKey;

    Host(String veid, String name, String apiKey) {
        this.veid = veid;
        this.name = name;
        this.apiKey = apiKey;
    }

    String veid() {
        return veid;
    }

    String name() {
        return name;
    }

    String key() {
        return apiKey;
    }
}
