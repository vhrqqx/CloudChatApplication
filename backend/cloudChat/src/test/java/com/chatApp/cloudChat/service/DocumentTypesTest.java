package com.chatApp.cloudChat.service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.apache.tika.Tika;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.mock.web.MockMultipartFile;

import static org.junit.jupiter.api.Assertions.*;

class DocumentTypesTest {
    private static MockMultipartFile container(String name, String entry) throws IOException {
        var bytes = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(bytes)) {
            zip.putNextEntry(new ZipEntry("[Content_Types].xml"));
            zip.write("<Types/>".getBytes(StandardCharsets.UTF_8));
            zip.putNextEntry(new ZipEntry(entry));
            zip.write("<data/>".getBytes(StandardCharsets.UTF_8));
        }
        return new MockMultipartFile("file", name, "application/octet-stream", bytes.toByteArray());
    }

    private static String refine(MockMultipartFile file) throws IOException {
        try (var input = file.getInputStream()) {
            return DocumentTypes.refine(file, file.getOriginalFilename(), new Tika().detect(input));
        }
    }

    @ParameterizedTest
    @CsvSource({
        "Báo giá.DOCX,word/document.xml,application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        "Doanh thu.xlsx,xl/workbook.xml,application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        "Tài liệu.zip,orders.csv,application/zip"
    })
    void detectsContainerAndKeepsOriginalBytes(String name, String entry, String type) throws IOException {
        var file = container(name, entry);
        var original = file.getBytes().clone();
        assertEquals(type, refine(file));
        assertArrayEquals(original, file.getInputStream().readAllBytes());
    }

    @ParameterizedTest
    @CsvSource({"sample.docx,xl/workbook.xml", "sample.xlsx,orders.csv"})
    void rejectsRenamedArchives(String name, String entry) throws IOException {
        var file = container(name, entry);
        assertThrows(IllegalArgumentException.class, () -> refine(file));
    }

    @Test
    void distinguishesCsvFromText() throws IOException {
        var bytes = "Mã,Số lượng\r\nA,10\r\n".getBytes(StandardCharsets.UTF_8);
        assertEquals("text/csv", refine(new MockMultipartFile("file", "Tháng 12.CSV", "text/plain", bytes)));
        assertEquals("text/plain", refine(new MockMultipartFile("file", "Tháng 12.txt", "text/plain", bytes)));
    }
}
