package dev.arif.minikv.client;

/** A pub/sub message delivered on a subscribed channel. */
public record Message(String channel, String message) {}
