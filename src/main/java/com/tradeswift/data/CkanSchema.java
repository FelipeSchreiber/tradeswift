package com.tradeswift.data;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Frictionless Data Package metadata model used by the CKAN catalog. */
public final class CkanSchema {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final DateTimeFormatter ISO_SECONDS = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ssxxx").withZone(ZoneOffset.UTC);

    private CkanSchema() {}

    public static String slugify(String value) {
        String ascii = value.trim().toLowerCase(Locale.ROOT);
        String slug = ascii.replaceAll("[^a-z0-9]+", "-").replaceAll("-{2,}", "-").replaceAll("^-|-$", "");
        return slug.isEmpty() ? "dataset" : slug;
    }

    public static String utcNowIso() { return ISO_SECONDS.format(Instant.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS)); }

    public static String frictionlessType(String pandasDtype) {
        String name = pandasDtype == null ? "" : pandasDtype.toLowerCase();
        if (name.startsWith("datetime")) return "datetime";
        if (name.startsWith("timedelta")) return "duration";
        if (name.startsWith("bool")) return "boolean";
        if (name.startsWith("int") || name.startsWith("uint")) return "integer";
        if (name.startsWith("float")) return "number";
        return "string";
    }

    public record Field(String name, String type, String description, String format) {
        public Field(String name) { this(name, "string", "", null); }
        public ObjectNode toJson() {
            ObjectNode node = JSON.createObjectNode().put("name", name).put("type", type);
            if (format != null && !format.isEmpty()) node.put("format", format);
            if (description != null && !description.isEmpty()) node.put("description", description);
            return node;
        }
    }

    public static final class Resource {
        public String name, path, format = "csv", description = "", mediatype = "text/csv", encoding = "utf-8";
        public List<Field> fields = new ArrayList<>();
        public List<String> primaryKey = new ArrayList<>();
        public Long bytes, rowcount;
        public String hash;
        public String created = utcNowIso(), lastModified = utcNowIso();
        public Resource(String name, String path) { this.name = name; this.path = path; }
        public ObjectNode toJson() {
            ObjectNode node = JSON.createObjectNode().put("name", name).put("path", path).put("format", format)
                    .put("mediatype", mediatype).put("encoding", encoding).put("created", created).put("last_modified", lastModified);
            putIfText(node, "description", description);
            if (bytes != null) node.put("bytes", bytes);
            if (hash != null) node.put("hash", hash);
            if (rowcount != null) node.put("rowcount", rowcount);
            if (!fields.isEmpty()) {
                ObjectNode schema = node.putObject("schema"); ArrayNode array = schema.putArray("fields");
                fields.forEach(f -> array.add(f.toJson()));
                if (!primaryKey.isEmpty()) schema.set("primaryKey", JSON.valueToTree(primaryKey));
            }
            return node;
        }
    }

    public static final class Dataset {
        public String name, title, ownerOrg, description = "", version = "1.0.0", homepage = "";
        public List<String> keywords = new ArrayList<>();
        public List<Map<String,String>> licenses = new ArrayList<>(), sources = new ArrayList<>();
        public Map<String,Object> extras = new LinkedHashMap<>();
        public List<Resource> resources = new ArrayList<>();
        public String created = utcNowIso(), lastModified = utcNowIso();
        public Dataset(String name, String title, String ownerOrg) {
            this.name = slugify(name); this.title = title; this.ownerOrg = slugify(ownerOrg);
        }
        public ObjectNode toDatapackage() {
            ObjectNode node = JSON.createObjectNode().put("name", name).put("title", title).put("description", description)
                    .put("owner_org", ownerOrg).put("version", version);
            node.set("keywords", JSON.valueToTree(keywords)); node.put("created", created).put("last_modified", lastModified);
            ArrayNode rs = node.putArray("resources");
            resources.forEach(r -> rs.add(r.toJson()));
            if (!homepage.isEmpty()) node.put("homepage", homepage);
            if (!licenses.isEmpty()) node.set("licenses", JSON.valueToTree(licenses));
            if (!sources.isEmpty()) node.set("sources", JSON.valueToTree(sources));
            if (!extras.isEmpty()) node.set("extras", JSON.valueToTree(extras));
            return node;
        }
    }

    public static List<Field> fieldsFromDtypes(Map<String,String> dtypes, Map<String,String> descriptions) {
        List<Field> result = new ArrayList<>();
        dtypes.forEach((name,dtype) -> result.add(new Field(name, frictionlessType(dtype), descriptions.getOrDefault(name, ""), null)));
        return result;
    }

    private static void putIfText(ObjectNode node, String key, String value) { if (value != null && !value.isEmpty()) node.put(key, value); }
}
