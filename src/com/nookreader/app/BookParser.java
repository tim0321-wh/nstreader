package com.nookreader.app;

import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserFactory;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URLDecoder;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

public class BookParser {

    public static BookModels.Book parseFile(File file) throws Exception {
        String name = file.getName().toLowerCase();
        if (name.endsWith(".epub")) {
            return parseEpub(file);
        }
        if (name.endsWith(".fb2.zip") || name.endsWith(".zip")) {
            return parseFb2Zip(file);
        }
        return parseFb2File(file);
    }

    private static BookModels.Book parseFb2File(File file) throws Exception {
        InputStream in = null;
        try {
            in = new FileInputStream(file);
            BookModels.Book book = parseFb2Stream(in, stripExtension(file.getName()));
            book.path = file.getAbsolutePath();
            return book;
        } finally {
            if (in != null) {
                try { in.close(); } catch (Exception ignored) {}
            }
        }
    }

    private static BookModels.Book parseFb2Zip(File file) throws Exception {
        ZipFile zf = null;
        InputStream in = null;
        try {
            zf = new ZipFile(file);
            ZipEntry target = null;
            Enumeration<? extends ZipEntry> entries = zf.entries();
            while (entries.hasMoreElements()) {
                ZipEntry e = entries.nextElement();
                if (!e.isDirectory() && e.getName().toLowerCase().endsWith(".fb2")) {
                    target = e;
                    break;
                }
            }
            if (target == null) {
                throw new Exception("В ZIP-архиве не найден файл .fb2");
            }
            in = zf.getInputStream(target);
            BookModels.Book book = parseFb2Stream(in, stripExtension(file.getName()));
            book.path = file.getAbsolutePath();
            return book;
        } finally {
            if (in != null) { try { in.close(); } catch (Exception ignored) {} }
            if (zf != null) { try { zf.close(); } catch (Exception ignored) {} }
        }
    }

    private static String detectXmlEncoding(BufferedInputStream bis) {
        String encoding = "UTF-8";
        try {
            bis.mark(512);
            byte[] header = new byte[512];
            int n = bis.read(header);
            bis.reset();
            if (n >= 3 && (header[0] & 0xFF) == 0xEF && (header[1] & 0xFF) == 0xBB && (header[2] & 0xFF) == 0xBF) {
                return "UTF-8";
            }
            if (n >= 2 && (header[0] & 0xFF) == 0xFF && (header[1] & 0xFF) == 0xFE) {
                return "UTF-16LE";
            }
            if (n >= 2 && (header[0] & 0xFF) == 0xFE && (header[1] & 0xFF) == 0xFF) {
                return "UTF-16BE";
            }
            if (n > 0) {
                String head = new String(header, 0, n, "ISO-8859-1");
                Matcher m = Pattern.compile("encoding\\s*=\\s*[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE).matcher(head);
                if (m.find()) {
                    String enc = m.group(1).trim();
                    if (enc.length() > 0) {
                        if (enc.equalsIgnoreCase("cp1251")) return "windows-1251";
                        return enc;
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return encoding;
    }

    private static BookModels.Book parseFb2Stream(InputStream raw, String fallbackTitle) throws Exception {
        BufferedInputStream bis = new BufferedInputStream(raw, 16384);
        String encoding = detectXmlEncoding(bis);

        BookModels.Book book = new BookModels.Book();
        book.title = fallbackTitle;
        book.author = "";

        XmlPullParserFactory factory = XmlPullParserFactory.newInstance();
        factory.setNamespaceAware(false);
        XmlPullParser parser = factory.newPullParser();
        parser.setInput(new InputStreamReader(bis, encoding));

        boolean inTitleInfo = false;
        boolean inBookTitle = false;
        boolean inAuthor = false;
        boolean inFirstName = false;
        boolean inLastName = false;
        boolean inBody = false;
        boolean skipBody = false;
        boolean inTitle = false;
        boolean inSubtitle = false;
        boolean inParagraph = false;
        int sectionDepth = 0;
        int currentChapterIdx = -1;
        int charOffset = 0;

        StringBuilder buf = new StringBuilder();
        StringBuilder titleBuf = new StringBuilder();
        String firstName = "";
        String lastName = "";

        int event = parser.getEventType();
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG) {
                String tag = parser.getName().toLowerCase();
                if (tag.equals("title-info")) {
                    inTitleInfo = true;
                } else if (inTitleInfo && tag.equals("book-title")) {
                    inBookTitle = true;
                    buf.setLength(0);
                } else if (inTitleInfo && tag.equals("author")) {
                    inAuthor = true;
                    firstName = "";
                    lastName = "";
                } else if (inAuthor && tag.equals("first-name")) {
                    inFirstName = true;
                    buf.setLength(0);
                } else if (inAuthor && tag.equals("last-name")) {
                    inLastName = true;
                    buf.setLength(0);
                } else if (tag.equals("body")) {
                    String bname = parser.getAttributeValue(null, "name");
                    inBody = true;
                    skipBody = (bname != null && bname.equalsIgnoreCase("notes"));
                } else if (inBody && !skipBody) {
                    if (tag.equals("section")) {
                        sectionDepth++;
                    } else if (tag.equals("title")) {
                        inTitle = true;
                        titleBuf.setLength(0);
                    } else if (tag.equals("subtitle")) {
                        inSubtitle = true;
                        buf.setLength(0);
                    } else if (tag.equals("p") || tag.equals("v") || tag.equals("text-author")) {
                        inParagraph = true;
                        buf.setLength(0);
                    } else if (tag.equals("empty-line")) {
                        book.blocks.add(new BookModels.Block(BookModels.BLOCK_EMPTY, Math.max(0, currentChapterIdx), "", charOffset));
                    }
                }
            } else if (event == XmlPullParser.TEXT) {
                String txt = parser.getText();
                if (txt != null) {
                    if (inBookTitle || inFirstName || inLastName || (inBody && !skipBody && (inParagraph || inSubtitle))) {
                        buf.append(txt);
                    } else if (inBody && !skipBody && inTitle) {
                        titleBuf.append(txt);
                    }
                }
            } else if (event == XmlPullParser.END_TAG) {
                String tag = parser.getName().toLowerCase();
                if (tag.equals("title-info")) {
                    inTitleInfo = false;
                } else if (inBookTitle && tag.equals("book-title")) {
                    String t = cleanText(buf.toString());
                    if (t.length() > 0) book.title = t;
                    inBookTitle = false;
                } else if (inFirstName && tag.equals("first-name")) {
                    firstName = cleanText(buf.toString());
                    inFirstName = false;
                } else if (inLastName && tag.equals("last-name")) {
                    lastName = cleanText(buf.toString());
                    inLastName = false;
                } else if (inAuthor && tag.equals("author")) {
                    String author = (firstName + " " + lastName).trim();
                    if (book.author.length() == 0 && author.length() > 0) {
                        book.author = author;
                    }
                    inAuthor = false;
                } else if (tag.equals("body")) {
                    inBody = false;
                    skipBody = false;
                    sectionDepth = 0;
                } else if (inBody && !skipBody) {
                    if (tag.equals("section")) {
                        if (sectionDepth > 0) sectionDepth--;
                    } else if (inTitle && tag.equals("title")) {
                        String chTitle = cleanText(titleBuf.toString());
                        if (chTitle.length() > 0) {
                            currentChapterIdx = book.chapters.size();
                            book.chapters.add(new BookModels.Chapter(currentChapterIdx, chTitle, book.blocks.size()));
                            book.blocks.add(new BookModels.Block(BookModels.BLOCK_TITLE, currentChapterIdx, chTitle, charOffset));
                            charOffset += chTitle.length() + 1;
                        }
                        inTitle = false;
                    } else if (inSubtitle && tag.equals("subtitle")) {
                        String sub = cleanText(buf.toString());
                        if (sub.length() > 0) {
                            if (currentChapterIdx < 0) {
                                currentChapterIdx = 0;
                                book.chapters.add(new BookModels.Chapter(0, book.title, 0));
                            }
                            book.blocks.add(new BookModels.Block(BookModels.BLOCK_SUBTITLE, currentChapterIdx, sub, charOffset));
                            charOffset += sub.length() + 1;
                        }
                        inSubtitle = false;
                    } else if (inParagraph && (tag.equals("p") || tag.equals("v") || tag.equals("text-author"))) {
                        String p = cleanText(buf.toString());
                        if (inTitle) {
                            if (p.length() > 0) {
                                if (titleBuf.length() > 0) titleBuf.append(' ');
                                titleBuf.append(p);
                            }
                        } else if (p.length() > 0) {
                            if (currentChapterIdx < 0) {
                                currentChapterIdx = 0;
                                book.chapters.add(new BookModels.Chapter(0, "Глава 1", 0));
                            }
                            book.blocks.add(new BookModels.Block(BookModels.BLOCK_PARAGRAPH, currentChapterIdx, p, charOffset));
                            charOffset += p.length() + 1;
                        }
                        inParagraph = false;
                    }
                }
            }
            event = parser.next();
        }

        if (book.chapters.size() == 0) {
            book.chapters.add(new BookModels.Chapter(0, book.title, 0));
        }
        book.totalChars = Math.max(1, charOffset);
        return book;
    }

    private static BookModels.Book parseEpub(File file) throws Exception {
        ZipFile zf = null;
        try {
            zf = new ZipFile(file);
            BookModels.Book book = new BookModels.Book();
            book.path = file.getAbsolutePath();
            book.title = stripExtension(file.getName());
            book.author = "";

            String containerXml = readZipText(zf, "META-INF/container.xml");
            String opfPath = extractAttr(containerXml, "full-path");
            if (opfPath == null || opfPath.length() == 0) {
                throw new Exception("EPUB: не найден rootfile в container.xml");
            }
            opfPath = decodePath(opfPath);
            String opfDir = parentDir(opfPath);
            String opfXml = readZipText(zf, opfPath);

            String title = extractTagText(opfXml, "dc:title");
            if (title == null) title = extractTagText(opfXml, "title");
            if (title != null && title.length() > 0) book.title = decodeEntities(title).trim();

            String creator = extractTagText(opfXml, "dc:creator");
            if (creator != null) book.author = decodeEntities(creator).trim();

            HashMap<String, String> manifest = new HashMap<String, String>();
            ArrayList<String> spine = new ArrayList<String>();
            String ncxPath = null;

            XmlPullParserFactory factory = XmlPullParserFactory.newInstance();
            factory.setNamespaceAware(false);
            XmlPullParser parser = factory.newPullParser();
            parser.setInput(new java.io.StringReader(opfXml));
            int ev = parser.getEventType();
            while (ev != XmlPullParser.END_DOCUMENT) {
                if (ev == XmlPullParser.START_TAG) {
                    String tag = localName(parser.getName());
                    if (tag.equals("item")) {
                        String id = parser.getAttributeValue(null, "id");
                        String href = parser.getAttributeValue(null, "href");
                        String media = parser.getAttributeValue(null, "media-type");
                        if (id != null && href != null) {
                            String resolved = resolveZipPath(opfDir, decodePath(href));
                            manifest.put(id, resolved);
                            if (media != null && media.indexOf("dtbncx") >= 0) {
                                ncxPath = resolved;
                            }
                        }
                    } else if (tag.equals("itemref")) {
                        String idref = parser.getAttributeValue(null, "idref");
                        if (idref != null) spine.add(idref);
                    }
                }
                ev = parser.next();
            }

            HashMap<String, String> tocMap = new HashMap<String, String>();
            if (ncxPath != null) {
                String ncxXml = readZipTextSafe(zf, ncxPath);
                if (ncxXml != null) {
                    parseNcx(ncxXml, parentDir(ncxPath), tocMap);
                }
            }

            int charOffset = 0;
            int chapterNum = 0;
            for (int i = 0; i < spine.size(); i++) {
                String href = manifest.get(spine.get(i));
                if (href == null) continue;
                String html = readZipTextSafe(zf, href);
                if (html == null || html.length() == 0) continue;

                String chTitle = tocMap.get(href);
                if (chTitle == null || chTitle.length() == 0) {
                    chTitle = extractFirstHeading(html);
                }
                if (chTitle == null || chTitle.length() == 0) {
                    chTitle = "Глава " + (chapterNum + 1);
                }

                int chapterIdx = book.chapters.size();
                ArrayList<ParsedHtmlBlock> parsed = extractHtmlBlocks(html);
                if (parsed.size() == 0) continue;

                book.chapters.add(new BookModels.Chapter(chapterIdx, chTitle, book.blocks.size()));
                chapterNum++;

                for (int j = 0; j < parsed.size(); j++) {
                    ParsedHtmlBlock hb = parsed.get(j);
                    book.blocks.add(new BookModels.Block(hb.type, chapterIdx, hb.text, charOffset));
                    charOffset += hb.text.length() + 1;
                }
            }

            if (book.chapters.size() == 0) {
                book.chapters.add(new BookModels.Chapter(0, book.title, 0));
                book.blocks.add(new BookModels.Block(BookModels.BLOCK_PARAGRAPH, 0, "Не удалось извлечь текст из EPUB.", 0));
                charOffset = 36;
            }
            book.totalChars = Math.max(1, charOffset);
            return book;
        } finally {
            if (zf != null) { try { zf.close(); } catch (Exception ignored) {} }
        }
    }

    private static void parseNcx(String ncxXml, String ncxDir, HashMap<String, String> out) {
        try {
            XmlPullParserFactory factory = XmlPullParserFactory.newInstance();
            factory.setNamespaceAware(false);
            XmlPullParser parser = factory.newPullParser();
            parser.setInput(new java.io.StringReader(ncxXml));
            boolean inText = false;
            String currentLabel = null;
            StringBuilder sb = new StringBuilder();
            int ev = parser.getEventType();
            while (ev != XmlPullParser.END_DOCUMENT) {
                if (ev == XmlPullParser.START_TAG) {
                    String tag = localName(parser.getName());
                    if (tag.equals("text")) {
                        inText = true;
                        sb.setLength(0);
                    } else if (tag.equals("content")) {
                        String src = parser.getAttributeValue(null, "src");
                        if (src != null && currentLabel != null && currentLabel.length() > 0) {
                            int hash = src.indexOf('#');
                            String filePart = hash >= 0 ? src.substring(0, hash) : src;
                            String resolved = resolveZipPath(ncxDir, decodePath(filePart));
                            if (!out.containsKey(resolved)) {
                                out.put(resolved, currentLabel);
                            }
                        }
                    }
                } else if (ev == XmlPullParser.TEXT && inText) {
                    sb.append(parser.getText());
                } else if (ev == XmlPullParser.END_TAG) {
                    String tag = localName(parser.getName());
                    if (tag.equals("text")) {
                        inText = false;
                        currentLabel = cleanText(decodeEntities(sb.toString()));
                    } else if (tag.equals("navpoint")) {
                        currentLabel = null;
                    }
                }
                ev = parser.next();
            }
        } catch (Exception ignored) {
        }
    }

    private static class ParsedHtmlBlock {
        final int type;
        final String text;
        ParsedHtmlBlock(int type, String text) {
            this.type = type;
            this.text = text;
        }
    }

    private static ArrayList<ParsedHtmlBlock> extractHtmlBlocks(String html) {
        ArrayList<ParsedHtmlBlock> out = new ArrayList<ParsedHtmlBlock>();
        String cleaned = html.replaceAll("(?is)<head[^>]*>.*?</head>", " ");
        cleaned = cleaned.replaceAll("(?is)<script[^>]*>.*?</script>", " ");
        cleaned = cleaned.replaceAll("(?is)<style[^>]*>.*?</style>", " ");
        cleaned = cleaned.replaceAll("(?is)<!--.*?-->", " ");

        cleaned = cleaned.replaceAll("(?i)<\\s*h[1-2][^>]*>", "\n\u0001T:");
        cleaned = cleaned.replaceAll("(?i)<\\s*h[3-6][^>]*>", "\n\u0001S:");
        cleaned = cleaned.replaceAll("(?i)<\\s*(p|div|li|blockquote|br)[^>]*>", "\n\u0001P:");
        cleaned = cleaned.replaceAll("(?i)</\\s*(p|div|li|blockquote|h[1-6])\\s*>", "\n");
        cleaned = cleaned.replaceAll("<[^>]+>", "");

        String[] lines = cleaned.split("\n");
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            int type = BookModels.BLOCK_PARAGRAPH;
            if (line.startsWith("\u0001T:")) {
                type = BookModels.BLOCK_TITLE;
                line = line.substring(3);
            } else if (line.startsWith("\u0001S:")) {
                type = BookModels.BLOCK_SUBTITLE;
                line = line.substring(3);
            } else if (line.startsWith("\u0001P:")) {
                line = line.substring(3);
            }
            line = cleanText(decodeEntities(line));
            if (line.length() > 0) {
                out.add(new ParsedHtmlBlock(type, line));
            }
        }
        return out;
    }

    private static String extractFirstHeading(String html) {
        Matcher m = Pattern.compile("(?is)<h[1-3][^>]*>(.*?)</h[1-3]>").matcher(html);
        if (m.find()) {
            String raw = m.group(1).replaceAll("<[^>]+>", "");
            return cleanText(decodeEntities(raw));
        }
        return null;
    }

    private static String extractAttr(String xml, String attrName) {
        Matcher m = Pattern.compile(attrName + "\\s*=\\s*[\"']([^\"']+)[\"']").matcher(xml);
        return m.find() ? m.group(1) : null;
    }

    private static String extractTagText(String xml, String tag) {
        Matcher m = Pattern.compile("(?is)<" + Pattern.quote(tag) + "[^>]*>(.*?)</" + Pattern.quote(tag) + ">").matcher(xml);
        return m.find() ? m.group(1) : null;
    }

    private static String readZipText(ZipFile zf, String path) throws Exception {
        String s = readZipTextSafe(zf, path);
        if (s == null) throw new Exception("Не найден файл в EPUB: " + path);
        return s;
    }

    private static String readZipTextSafe(ZipFile zf, String path) {
        ZipEntry e = zf.getEntry(path);
        if (e == null) {
            Enumeration<? extends ZipEntry> all = zf.entries();
            String norm = path.replace('\\', '/');
            while (norm.startsWith("/")) norm = norm.substring(1);
            while (all.hasMoreElements()) {
                ZipEntry c = all.nextElement();
                if (c.getName().equalsIgnoreCase(norm)) {
                    e = c;
                    break;
                }
            }
        }
        if (e == null) return null;
        InputStream in = null;
        try {
            in = zf.getInputStream(e);
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                bos.write(buf, 0, n);
            }
            return new String(bos.toByteArray(), "UTF-8");
        } catch (Exception ignored) {
            return null;
        } finally {
            if (in != null) { try { in.close(); } catch (Exception ignored) {} }
        }
    }

    private static String localName(String qname) {
        if (qname == null) return "";
        int colon = qname.indexOf(':');
        return (colon >= 0 ? qname.substring(colon + 1) : qname).toLowerCase();
    }

    private static String parentDir(String path) {
        int slash = path.lastIndexOf('/');
        return slash >= 0 ? path.substring(0, slash + 1) : "";
    }

    private static String resolveZipPath(String baseDir, String rel) {
        if (rel.startsWith("/")) rel = rel.substring(1);
        String combined = baseDir + rel;
        String[] parts = combined.split("/");
        ArrayList<String> stack = new ArrayList<String>();
        for (int i = 0; i < parts.length; i++) {
            String p = parts[i];
            if (p.length() == 0 || p.equals(".")) continue;
            if (p.equals("..")) {
                if (stack.size() > 0) stack.remove(stack.size() - 1);
            } else {
                stack.add(p);
            }
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < stack.size(); i++) {
            if (i > 0) sb.append('/');
            sb.append(stack.get(i));
        }
        return sb.toString();
    }

    private static String decodePath(String p) {
        try {
            return URLDecoder.decode(p, "UTF-8");
        } catch (Exception e) {
            return p;
        }
    }

    private static String stripExtension(String name) {
        String low = name.toLowerCase();
        if (low.endsWith(".fb2.zip")) return name.substring(0, name.length() - 8);
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    private static String cleanText(String s) {
        if (s == null) return "";
        s = s.replace('\u00A0', ' ').replace('\t', ' ').replace('\r', ' ').replace('\n', ' ');
        return s.replaceAll(" {2,}", " ").trim();
    }

    private static String decodeEntities(String s) {
        if (s == null || s.indexOf('&') < 0) return s == null ? "" : s;
        s = s.replace("&nbsp;", " ")
             .replace("&mdash;", "—")
             .replace("&ndash;", "–")
             .replace("&laquo;", "«")
             .replace("&raquo;", "»")
             .replace("&hellip;", "…")
             .replace("&quot;", "\"")
             .replace("&apos;", "'")
             .replace("&lsquo;", "‘")
             .replace("&rsquo;", "’")
             .replace("&ldquo;", "“")
             .replace("&rdquo;", "”")
             .replace("&lt;", "<")
             .replace("&gt;", ">")
             .replace("&amp;", "&");
        Matcher m = Pattern.compile("&#(x?[0-9a-fA-F]+);").matcher(s);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            try {
                String code = m.group(1);
                int cp = code.startsWith("x") || code.startsWith("X")
                        ? Integer.parseInt(code.substring(1), 16)
                        : Integer.parseInt(code, 10);
                m.appendReplacement(sb, Matcher.quoteReplacement(String.valueOf((char) cp)));
            } catch (Exception e) {
                m.appendReplacement(sb, "");
            }
        }
        m.appendTail(sb);
        return sb.toString();
    }

    public static BookModels.Book createDemoBook() {
        BookModels.Book book = new BookModels.Book();
        book.path = "__DEMO__";
        book.title = "Пробная книга";
        book.author = "Демо-режим";
        book.isDemo = true;

        String[][] chapters = new String[][] {
            { "Переправа",
              "На старой переправе всегда пахло дымом, мокрой древесиной и речным илом. Утром над водой держался плотный туман, и только скрип якорной цепи подсказывал, что паром ещё на месте.",
              "Смотритель знал каждого, кто приходил сюда к первому рейсу: печника с соседнего хутора, почтальона с тяжёлой кожаной сумкой и молчаливую учительницу, всегда носившую зонт." },
            { "Керосиновая лампа",
              "По вечерам ветер усиливался, и фонарь у причала начинал качаться, рисуя на досках длинные подвижные тени. Стекло лампы приходилось протирать дважды, иначе свет становился мутным.",
              "В углу сторожки дремал рыжий кот. Он просыпался только тогда, когда на плите начинал посвистывать жестяной чайник, или когда кто-то тянул за медную ручку двери." },
            { "Вечер у переправы",
              "К вечеру снег пошёл гуще, и огни на дальнем берегу стали едва различимы. Смотритель прибавил фитиль в лампе, придвинул стул к печи и раскрыл толстую тетрадь, в которую уже много лет записывал погоду.",
              "Писал он коротко: ветер северный, лёд у причала крепкий, паром не ходил. Иногда на полях появлялось что-нибудь постороннее — цена на керосин, имя приезжего или рисунок лодки.",
              "— Опять никто не придёт, — сказал он коту.",
              "Кот не согласился. Он поднял голову, долго смотрел на дверь и наконец спрыгнул с лавки. Через минуту в сенях действительно послышались шаги, затем осторожный стук." },
            { "Ночной гость",
              "На пороге стоял высокий человек в тёмном пальто, припорошённом снегом до самых плеч. В руках он держал небольшой фанерный чемоданчик, перетянутый ремнём.",
              "— Говорят, вы знаете все расписания, — произнёс он и аккуратно отряхнул рукав у самого входа. — Мне нужно на ту сторону ещё до рассвета.",
              "Смотритель посмотрел на замёрзшее окно, потом на карту реки и молча поставил на стол вторую кружку." }
        };

        int offset = 0;
        for (int i = 0; i < chapters.length; i++) {
            String title = chapters[i][0];
            book.chapters.add(new BookModels.Chapter(i, title, book.blocks.size()));
            book.blocks.add(new BookModels.Block(BookModels.BLOCK_TITLE, i, title, offset));
            offset += title.length() + 1;
            for (int p = 1; p < chapters[i].length; p++) {
                String txt = chapters[i][p];
                book.blocks.add(new BookModels.Block(BookModels.BLOCK_PARAGRAPH, i, txt, offset));
                offset += txt.length() + 1;
            }
        }
        book.totalChars = Math.max(1, offset);
        return book;
    }
}
