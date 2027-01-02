/*
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements.  See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership.  The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance
 * with the License.  You may obtain a copy of the License at
 *
 *   http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied.  See the License for the
 * specific language governing permissions and limitations
 * under the License.
 */
package org.netbeans.modules.acp.ui;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds file references such as {@code src/Foo.java:12}, {@code Foo.java:12-20}
 * or {@code /abs/pom.xml} in plain text, so that agent messages can link them
 * to the editor.
 */
final class AcpFileReferences {

    private static final Pattern REFERENCE = Pattern.compile(
            "(?<![\\w.$@+~/\\\\:-])" // NOI18N not inside a word, path or URL
            + "(?<path>(?:[A-Za-z]:[\\\\/]|~?/)?" // NOI18N optional root
            + "(?:[\\w.$@+-]+[\\\\/])*" // NOI18N directories
            + "[\\w$@+-][\\w.$@+-]*\\.(?<ext>[A-Za-z][A-Za-z0-9]*))" // NOI18N file name
            + "(?::(?<line>\\d{1,7})(?:-\\d{1,7}|:\\d{1,7})?)?" // NOI18N :line, :line-line or :line:column
            + "(?![\\w$@+~/\\\\-])"); // NOI18N

    /**
     * Extensions recognized without a directory part. A bare {@code name.ext}
     * is otherwise too often a Java class name, a host name or an abbreviation.
     */
    private static final Set<String> SOURCE_EXTENSIONS = Set.of(
            "adoc", "bat", "c", "cc", "cjs", "conf", "cpp", "cs", "css", "csv", "dart", "form", // NOI18N
            "ftl", "go", "gradle", "groovy", "h", "hpp", "htm", "html", "ini", "java", "js", // NOI18N
            "json", "jsp", "jsx", "kt", "kts", "less", "lua", "md", "mf", "mjs", "php", "pl", // NOI18N
            "properties", "ps1", "py", "rb", "rs", "rst", "scala", "scss", "sh", "sql", "svg", // NOI18N
            "swift", "tag", "tex", "toml", "ts", "tsx", "txt", "vue", "xhtml", "xml", "xsd", // NOI18N
            "yaml", "yml"); // NOI18N

    private static final int MAX_PATH_LENGTH = 1_024;

    /** A file reference at {@code [start, end)} of the scanned text. */
    record Reference(int start, int end, String path, Integer line) {

        /** The {@code acp-nav:} URL understood by {@link AcpLocationNavigator}. */
        String navUrl() {
            return "acp-nav:" + path + (line == null ? "" : ":" + line); // NOI18N
        }
    }

    private AcpFileReferences() {
    }

    static List<Reference> find(CharSequence text) {
        List<Reference> references = new ArrayList<>();
        if (text == null || text.length() == 0) {
            return references;
        }
        Matcher matcher = REFERENCE.matcher(text);
        while (matcher.find()) {
            String path = matcher.group("path"); // NOI18N
            String ext = matcher.group("ext").toLowerCase(Locale.ROOT); // NOI18N
            boolean hasDirectory = path.indexOf('/') >= 0 || path.indexOf('\\') >= 0;
            if (path.length() > MAX_PATH_LENGTH || !hasDirectory && !SOURCE_EXTENSIONS.contains(ext)) {
                continue;
            }
            String line = matcher.group("line"); // NOI18N
            Integer lineNumber = line == null ? null : Integer.valueOf(line);
            if (lineNumber != null && lineNumber == 0) {
                lineNumber = null;
            }
            references.add(new Reference(matcher.start(), matcher.end(), path, lineNumber));
        }
        return references;
    }
}
