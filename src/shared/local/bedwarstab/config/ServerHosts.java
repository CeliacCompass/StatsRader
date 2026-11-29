package local.bedwarstab.config;

import java.util.*;

/** Explicit additional addresses; an alias never grants access to its subdomains. */
public final class ServerHosts {
    public final Set<String> aliases;
    private ServerHosts(Set<String> aliases) { this.aliases = Collections.unmodifiableSet(new LinkedHashSet<>(aliases)); }
    public static String normalize(String value) {
        if (value == null) throw new IllegalArgumentException("Server address missing");
        String host = value.trim().toLowerCase(Locale.ROOT);
        int colon = host.indexOf(':');
        if (colon >= 0) {
            String port = host.substring(colon + 1);
            if (!port.matches("[0-9]{1,5}") || Integer.parseInt(port) < 1 || Integer.parseInt(port) > 65535) throw new IllegalArgumentException("Invalid server port");
            host = host.substring(0, colon);
        }
        if (host.endsWith(".")) host = host.substring(0, host.length() - 1);
        if (host.length() > 253 || !host.matches("[a-z0-9](?:[a-z0-9.-]*[a-z0-9])?")) throw new IllegalArgumentException("Enter server addresses only, without protocol, path or wildcard");
        for (String label : host.split("\\.", -1)) if (label.isEmpty() || label.length() > 63 || label.startsWith("-") || label.endsWith("-")) throw new IllegalArgumentException("Invalid server name");
        return host;
    }
    public static ServerHosts parse(String value) {
        Set<String> hosts = new TreeSet<>();
        if (value != null && !value.trim().isEmpty()) for (String host : value.split(",")) hosts.add(normalize(host));
        return new ServerHosts(hosts);
    }
    public static ServerHosts from(Properties properties) { return parse(properties.getProperty("hypixelAliases", "")); }
    public String setting() { return String.join(",", new TreeSet<>(aliases)); }
    public boolean allows(String address) {
        try {
            String host = normalize(address);
            return host.equals("hypixel.net") || host.endsWith(".hypixel.net") || aliases.contains(host);
        } catch (IllegalArgumentException ignored) { return false; }
    }
}
