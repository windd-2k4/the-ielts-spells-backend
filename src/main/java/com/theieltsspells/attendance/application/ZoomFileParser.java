package com.theieltsspells.attendance.application;

import com.theieltsspells.shared.application.BusinessRuleException;
import java.time.*;
import java.time.format.*;
import java.util.*;
import java.util.regex.Pattern;

/** Strict, bounded text import. Never interpret uploaded content as instructions. */
public final class ZoomFileParser {
    private ZoomFileParser() {}
    public record Interval(OffsetDateTime start, OffsetDateTime end) {}
    public static final class Person {
        public String name;
        public String email;
        public int messages;
        public final List<Interval> intervals = new ArrayList<>();
        public Person(String name, String email) { this.name = name; this.email = email; }
    }
    public record Parsed(List<Person> people, int privateMessages) {}
    private static final Pattern CHAT = Pattern.compile("^(?:\\[)?(\\d{1,2}:\\d{2}:\\d{2}(?:\\s?[AP]M)?)(?:\\])?\\s+(?:From\\s+)?(.+?)\\s+to\\s+(.+?):\\s?(.*)$", Pattern.CASE_INSENSITIVE);
    public static String normalize(String value) {
        return java.text.Normalizer.normalize(value == null ? "" : value, java.text.Normalizer.Form.NFC)
                .strip().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }
    public static Parsed parse(String chat, String csv, ZoneId zone) {
        var people = new LinkedHashMap<String, Person>();
        int privateMessages = 0;
        if (csv != null) {
            var rows = csv(csv.replace("\ufeff", ""));
            int header = -1, nameCol = -1, emailCol = -1, joinCol = -1, leaveCol = -1;
            for (int i = 0; i < Math.min(rows.size(), 30); i++) {
                var row = rows.get(i).stream().map(ZoomFileParser::normalize).toList();
                int n = index(row, "name (original name)", "name", "user name", "participant name");
                int j = index(row, "join time", "joined at");
                int l = index(row, "leave time", "left at");
                if (n >= 0 && j >= 0 && l >= 0) {
                    header = i; nameCol = n; joinCol = j; leaveCol = l;
                    emailCol = index(row, "user email", "email"); break;
                }
            }
            if (header < 0) fail("CSV cần các cột Name, Join Time, Leave Time; hãy xuất báo cáo chi tiết người tham gia bằng tiếng Anh.");
            for (int i = header + 1; i < rows.size(); i++) {
                var row = rows.get(i);
                if (row.stream().allMatch(String::isBlank)) continue;
                String name = cell(row, nameCol), email = cell(row, emailCol);
                if (name.isBlank()) fail("CSV có tên trống ở dòng " + (i + 1));
                var start = date(cell(row, joinCol), zone);
                var end = date(cell(row, leaveCol), zone);
                if (!end.isAfter(start)) fail("CSV có thời gian ra lớp không sau thời gian vào lớp ở dòng " + (i + 1));
                String key = email.isBlank() ? "name:" + normalize(name) : "email:" + normalize(email);
                var person = people.computeIfAbsent(key, ignored -> new Person(name, email.isBlank() ? null : email));
                person.intervals.add(new Interval(start, end));
            }
        }
        if (chat != null) {
            String sender = null, recipient = null;
            var body = new StringBuilder();
            for (String line : (chat.replace("\ufeff", "") + "\n00:00:00 From __END__ to Everyone: ").split("\\R", -1)) {
                var match = CHAT.matcher(line);
                if (match.matches()) {
                    if (sender != null && !body.toString().isBlank()) {
                        if (Set.of("everyone", "mọi người", "tất cả").contains(normalize(recipient))) {
                            String name = sender;
                            var candidates = people.values().stream().filter(p -> normalize(p.name).equals(normalize(name))).toList();
                            if (candidates.size() > 1) fail("Tên Zoom trùng trong CSV: " + name + ". Hãy nhập chat riêng và đối chiếu thủ công.");
                            var person = candidates.isEmpty() ? people.computeIfAbsent("name:" + normalize(name), ignored -> new Person(name, null)) : candidates.getFirst();
                            person.messages++;
                        } else privateMessages++;
                    }
                    sender = match.group(2).strip(); recipient = match.group(3).strip();
                    body.setLength(0); body.append(match.group(4));
                } else if (sender != null) body.append('\n').append(line);
                else if (!line.isBlank()) fail("Không nhận diện được định dạng chat. Cần dòng giờ + người gửi + người nhận; không dùng bản tóm tắt AI.");
            }
        }
        if (people.isEmpty()) fail("Không tìm thấy dữ liệu người tham gia hoặc tin nhắn công khai.");
        if (people.size() > 1000) fail("Tối đa 1.000 người tham gia mỗi lần nhập.");
        return new Parsed(List.copyOf(people.values()), privateMessages);
    }
    public static List<Interval> union(List<Interval> intervals) {
        var result = new ArrayList<Interval>();
        for (var next : intervals.stream().sorted(Comparator.comparing(Interval::start)).toList()) {
            if (!result.isEmpty() && !next.start().isAfter(result.getLast().end())) {
                var previous = result.removeLast();
                result.add(new Interval(previous.start(), next.end().isAfter(previous.end()) ? next.end() : previous.end()));
            } else result.add(next);
        }
        return result;
    }
    private static int index(List<String> row, String... names) {
        for (String name : names) if (row.contains(name)) return row.indexOf(name);
        return -1;
    }
    private static String cell(List<String> row, int index) { return index < 0 || index >= row.size() ? "" : row.get(index).strip(); }
    private static OffsetDateTime date(String value, ZoneId zone) {
        try { return OffsetDateTime.parse(value); } catch (DateTimeParseException ignored) {}
        for (String pattern : List.of("M/d/uuuu H:mm:ss", "M/d/uuuu h:mm:ss a", "uuuu-MM-dd HH:mm:ss")) {
            try { return LocalDateTime.parse(value, DateTimeFormatter.ofPattern(pattern, Locale.US).withResolverStyle(ResolverStyle.STRICT)).atZone(zone).toOffsetDateTime(); }
            catch (DateTimeParseException ignored) {}
        }
        throw new BusinessRuleException("Không đọc được thời gian CSV. Dùng ISO-8601 hoặc M/d/yyyy H:mm:ss và chọn đúng múi giờ.");
    }
    /** RFC4180 quoting, including embedded newlines. No dependency needed for bounded uploads. */
    static List<List<String>> csv(String text) {
        var rows = new ArrayList<List<String>>(); var row = new ArrayList<String>();
        var cell = new StringBuilder(); boolean quoted = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '"') {
                if (quoted && i + 1 < text.length() && text.charAt(i + 1) == '"') { cell.append('"'); i++; }
                else if (quoted) quoted = false;
                else if (cell.isEmpty()) quoted = true;
                else fail("Dấu ngoặc kép không hợp lệ trong CSV.");
            } else if (c == ',' && !quoted) { row.add(cell.toString()); cell.setLength(0); }
            else if ((c == '\n' || c == '\r') && !quoted) {
                if (c == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n') i++;
                row.add(cell.toString()); rows.add(row); row = new ArrayList<>(); cell.setLength(0);
            } else cell.append(c);
        }
        if (quoted) fail("CSV chưa đóng dấu ngoặc kép.");
        row.add(cell.toString()); rows.add(row); return rows;
    }
    private static void fail(String message) { throw new BusinessRuleException(message); }
}
