package com.moviestreamer.player;

import java.util.List;

class Movie {
    final String title, url, key;
    Movie(String title, String url) {
        this.title = title;
        this.url = url;
        this.key = title; // stable even if the phone's IP changes
    }
}

class Server {
    String name, host, password = "";
    int port;
    Server(String name, String host, int port) { this.name = name; this.host = host; this.port = port; }
    String base() { return "http://" + host + ":" + port; }
    String id() { return host + ":" + port; }
}

/** Hand-off between the library screen and the player. */
class Session {
    static List<Movie> movies;
    static int index;
    static String password;
}
