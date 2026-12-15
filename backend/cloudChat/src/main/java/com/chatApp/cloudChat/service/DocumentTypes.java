package com.chatApp.cloudChat.service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Locale;
import java.util.zip.ZipFile;
import org.springframework.web.multipart.MultipartFile;

/** Container detection without extracting or executing user documents. */
final class DocumentTypes {
    private DocumentTypes() {}

    static String refine(MultipartFile file, String name, String detected) throws IOException {
        String ext = name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
        if ("csv".equals(ext) && "text/plain".equals(detected)) return "text/csv";
        if (ext.equals("docx") || ext.equals("xlsx") || ext.equals("zip")) {
            try (var in = file.getInputStream()) {
                if (in.read() != 'P' || in.read() != 'K') return detected;
            }
            var temp = Files.createTempFile("cloudchat-office-", ".zip");
            try {
                file.transferTo(temp);
                try (var zip = new ZipFile(temp.toFile())) {
                    if (ext.equals("zip")) return "application/zip";
                    boolean word = ext.equals("docx");
                    if (zip.getEntry("[Content_Types].xml") == null ||
                            zip.getEntry(word ? "word/document.xml" : "xl/workbook.xml") == null) {
                        throw new IllegalArgumentException("Cấu trúc tệp Word hoặc Excel không hợp lệ.");
                    }
                    return "application/vnd.openxmlformats-officedocument." +
                            (word ? "wordprocessingml.document" : "spreadsheetml.sheet");
                }
            } finally {
                Files.deleteIfExists(temp);
            }
        }
        if ((ext.equals("doc") || ext.equals("xls")) && "application/x-tika-msoffice".equals(detected)) {
            // Legacy OLE stream names are stored in UTF-16LE.
            try (var in = file.getInputStream()) {
                String directory = new String(in.readNBytes(1024 * 1024), StandardCharsets.UTF_16LE);
                if (ext.equals("doc") && directory.contains("WordDocument\0")) return "application/msword";
                if (ext.equals("xls") && (directory.contains("Workbook\0") || directory.contains("Book\0")))
                    return "application/vnd.ms-excel";
            }
        }
        return detected;
    }
}
