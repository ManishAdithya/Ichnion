package dev.ichnion.common.aws;

import dev.ichnion.common.service.Gzip;
import dev.ichnion.common.service.SnapshotStore;
import java.util.List;
import java.util.Optional;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.ObjectIdentifier;
import software.amazon.awssdk.services.s3.model.ServerSideEncryption;

/** Keeps snapshots in a private, encrypted S3 bucket. */
public class S3SnapshotStore implements SnapshotStore {

    private final S3Client s3;
    private final String bucket;

    public S3SnapshotStore(S3Client s3, String bucket) {
        this.s3 = s3;
        this.bucket = bucket;
    }

    @Override
    public void put(String key, byte[] content) {
        s3.putObject(r -> r.bucket(bucket).key(key).contentType("application/gzip")
                .serverSideEncryption(ServerSideEncryption.AES256), RequestBody.fromBytes(Gzip.compress(content)));
    }

    @Override
    public Optional<byte[]> find(String key) {
        try {
            return Optional.of(Gzip.expand(s3.getObjectAsBytes(r -> r.bucket(bucket).key(key)).asByteArray()));
        } catch (NoSuchKeyException e) {
            return Optional.empty();
        }
    }

    @Override
    public List<String> delete(List<String> keys) {
        var response = s3.deleteObjects(r -> r.bucket(bucket).delete(d -> d.quiet(false)
                .objects(keys.stream().map(k -> ObjectIdentifier.builder().key(k).build()).toList())));
        return response.deleted().stream().map(d -> d.key()).toList();
    }
}
