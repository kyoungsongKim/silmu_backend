package silmu.portal.common;

import java.io.*;
import java.nio.file.*;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class PrivateFiles {
    private final Path root;
    private final SecretCrypto crypto;
    public PrivateFiles(@Value("${portal.files:uploads}") String root, SecretCrypto crypto) {
        this.root = Path.of(root).toAbsolutePath().normalize(); this.crypto = crypto;
    }
    public String store(byte[] content) {
        if (content.length == 0 || content.length > 20 * 1024 * 1024) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"cb.invalidFile");
        try {
            Files.createDirectories(root);
            String id = UUID.randomUUID().toString();
            Files.write(root.resolve(id),crypto.encrypt(content),StandardOpenOption.CREATE_NEW);
            if(org.springframework.transaction.support.TransactionSynchronizationManager.isSynchronizationActive())
                org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(new org.springframework.transaction.support.TransactionSynchronization(){
                    @Override public void afterCompletion(int status) {
                        if(status!=STATUS_COMMITTED)try{Files.deleteIfExists(root.resolve(id));}catch(IOException ignored){}
                    }
                });
            return id;
        } catch (IOException ex) { throw new UncheckedIOException(ex); }
    }
    public byte[] read(String id) {
        if (!id.matches("[a-f0-9-]{36}")) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        try { return crypto.decrypt(Files.readAllBytes(root.resolve(id))); }
        catch (NoSuchFileException ex) { throw new ResponseStatusException(HttpStatus.NOT_FOUND); }
        catch (IOException ex) { throw new UncheckedIOException(ex); }
    }
}
