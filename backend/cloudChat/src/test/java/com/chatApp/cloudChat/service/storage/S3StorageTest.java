package com.chatApp.cloudChat.service.storage;

import com.chatApp.cloudChat.config.S3Config;
import com.chatApp.cloudChat.exception.AttachmentNotFoundException;
import com.chatApp.cloudChat.exception.StorageException;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockMultipartFile;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.http.AbortableInputStream;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class S3StorageTest {

    @Test
    void s3ConfigFailsFastWhenRegionIsMissing() {
        S3Config config = new S3Config();
        assertThrows(IllegalStateException.class, () -> config.s3Client("", "", "", ""));
    }

    @Test
    void s3ConfigFailsFastWhenOnlyOneStaticCredentialIsProvided() {
        S3Config config = new S3Config();
        assertThrows(IllegalStateException.class, () -> config.s3Client("ap-southeast-1", "AKIA_TEST", "", ""));
        assertThrows(IllegalStateException.class, () -> config.s3Client("ap-southeast-1", "", "SECRET_TEST", ""));
    }

    @Test
    void s3ConfigBuildsClientWithDefaultProviderOrStaticCredentials() {
        S3Config config = new S3Config();
        try (S3Client defaultChainClient = config.s3Client("ap-southeast-1", "", "", "");
             S3Client basicCredsClient = config.s3Client("ap-southeast-1", "AKIA_TEST", "SECRET_TEST", "");
             S3Client sessionCredsClient = config.s3Client("ap-southeast-1", "ASIA_TEST", "SECRET_TEST", "TOKEN_TEST")) {
            assertNotNull(defaultChainClient);
            assertNotNull(basicCredsClient);
            assertNotNull(sessionCredsClient);
        }
    }

    @Test
    void s3FileStorageFailsFastWhenBucketIsMissing() {
        S3Client client = mock(S3Client.class);
        assertThrows(IllegalStateException.class, () -> new S3FileStorage(client, "  "));
    }

    @Test
    void storeUploadsObjectWithExpectedMetadata() {
        S3Client client = mock(S3Client.class);
        S3FileStorage storage = new S3FileStorage(client, "cloudchat-bucket");
        byte[] content = "hello s3".getBytes(StandardCharsets.UTF_8);
        MockMultipartFile file = new MockMultipartFile("file", "note.txt", "text/plain", content);

        storage.store(file, "attachments/123-note.txt", "text/plain");

        ArgumentCaptor<PutObjectRequest> requestCaptor = ArgumentCaptor.forClass(PutObjectRequest.class);
        verify(client).putObject(requestCaptor.capture(), any(RequestBody.class));
        PutObjectRequest request = requestCaptor.getValue();
        assertEquals("cloudchat-bucket", request.bucket());
        assertEquals("attachments/123-note.txt", request.key());
        assertEquals("text/plain", request.contentType());
        assertEquals("attachment", request.contentDisposition());
        assertEquals(content.length, request.contentLength());
    }

    @Test
    void loadReturnsStreamAndMapsErrors() throws Exception {
        S3Client client = mock(S3Client.class);
        S3FileStorage storage = new S3FileStorage(client, "cloudchat-bucket");
        byte[] payload = "downloaded".getBytes(StandardCharsets.UTF_8);
        ResponseInputStream<GetObjectResponse> responseStream = new ResponseInputStream<>(
                GetObjectResponse.builder().build(),
                AbortableInputStream.create(new ByteArrayInputStream(payload)));

        when(client.getObject(any(GetObjectRequest.class))).thenReturn(responseStream);
        byte[] actual = storage.load("attachments/ok.txt").getInputStream().readAllBytes();
        assertArrayEquals(payload, actual);

        when(client.getObject(any(GetObjectRequest.class)))
                .thenThrow(NoSuchKeyException.builder().message("missing").build());
        assertThrows(AttachmentNotFoundException.class, () -> storage.load("attachments/missing.txt"));

        when(client.getObject(any(GetObjectRequest.class)))
                .thenThrow(S3Exception.builder().message("denied").statusCode(403).build());
        assertThrows(StorageException.class, () -> storage.load("attachments/denied.txt"));
    }

    @Test
    void deleteRemovesObjectAndMapsErrors() {
        S3Client client = mock(S3Client.class);
        S3FileStorage storage = new S3FileStorage(client, "cloudchat-bucket");

        storage.delete("attachments/old.txt");
        ArgumentCaptor<DeleteObjectRequest> requestCaptor = ArgumentCaptor.forClass(DeleteObjectRequest.class);
        verify(client).deleteObject(requestCaptor.capture());
        assertEquals("cloudchat-bucket", requestCaptor.getValue().bucket());
        assertEquals("attachments/old.txt", requestCaptor.getValue().key());

        when(client.deleteObject(any(DeleteObjectRequest.class)))
                .thenThrow(S3Exception.builder().message("boom").statusCode(500).build());
        assertThrows(StorageException.class, () -> storage.delete("attachments/fail.txt"));
    }
}
