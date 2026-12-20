package dev.ichnion.common.aws;

import dev.ichnion.common.IchnionProperties;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Optional;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.ObjectIdentifier;
import software.amazon.awssdk.services.s3.model.ServerSideEncryption;

/** Historical page content in a private bucket. Object keys stay inside the backend. */
@Component
public class SnapshotStore {

    private final S3Client s3;
    private final String bucket;

    public SnapshotStore(S3Client s3, IchnionProperties properties) {
        this.s3 = s3;
        this.bucket = properties.aws().bucket();
    }

    public void put(String key, byte[] content) {
        ByteArrayOutputStream compressed = new ByteArrayOutputStream();
        try (GZIPOutputStream gzip = new GZIPOutputStream(compressed)) {
            gzip.write(content);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        s3.putObject(r -> r.bucket(bucket).key(key).contentType("application/gzip")
                .serverSideEncryption(ServerSideEncryption.AES256), RequestBody.fromBytes(compressed.toByteArray()));
    }

    /** Empty when the object is gone, for example after LocalStack restarts. */
    public Optional<byte[]> find(String key) {
        try {
            return Optional.of(unzip(s3.getObjectAsBytes(r -> r.bucket(bucket).key(key)).asByteArray()));
        } catch (NoSuchKeyException e) {
            return Optional.empty();
        }
    }

    private static byte[] unzip(byte[] compressed) {
        try (GZIPInputStream gzip = new GZIPInputStream(new ByteArrayInputStream(compressed))) {
            return gzip.readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Deletes up to 1000 objects. Returns the keys that are gone. */
    public List<String> delete(List<String> keys) {
        var response = s3.deleteObjects(r -> r.bucket(bucket).delete(d -> d.quiet(false)
                .objects(keys.stream().map(k -> ObjectIdentifier.builder().key(k).build()).toList())));
        return response.deleted().stream().map(d -> d.key()).toList();
    }
}
