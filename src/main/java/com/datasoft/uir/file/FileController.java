package com.datasoft.uir.file;

import com.datasoft.uir.auth.CurrentUser;
import com.datasoft.uir.auth.Me;
import com.datasoft.uir.file.FileService.Download;
import java.nio.charset.StandardCharsets;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** Files (11.2). */
@RestController
@RequestMapping("/api/v1")
public class FileController {

    private final FileService files;

    public FileController(FileService files) {
        this.files = files;
    }

    @PostMapping(path = "/files", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    FileView uploadFile(@Me CurrentUser me, @RequestPart MultipartFile file) {
        return files.upload(me, file);
    }

    @GetMapping("/files/{id}")
    ResponseEntity<Resource> downloadFile(@Me CurrentUser me, @PathVariable long id) {
        Download file = files.download(me, id);
        // Always as a download, never opened inside the page (11.2).
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(file.contentType()))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(file.name(), StandardCharsets.UTF_8).build().toString())
                .body(new ByteArrayResource(file.bytes()));
    }
}
