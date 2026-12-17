package com.readyroad.readyroadbackend.integration.phase6;

import com.readyroad.readyroadbackend.domain.entity.User;
import com.readyroad.readyroadbackend.domain.repository.UserRepository;
import com.readyroad.readyroadbackend.testsupport.PostgresTestDatabase;
import com.readyroad.readyroadbackend.testsupport.TestUsers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.util.UriUtils;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Phase 6: image and media access, against the media routes that exist today.
 *
 * <p>The backend serves {@code /images/signs|quiz|lessons|articles/**} as public, read-only
 * static files (see {@code WebConfig} and {@code SecurityConfig}). There is no
 * {@code /api/images/{id}} endpoint, which is what the earlier placeholder assumed. Media changes
 * go through admin endpoints such as {@code DELETE /api/admin/lessons/media/{assetId}}.
 *
 * <p>The tests only read the image files that are already in {@code public/images}; they never
 * upload, change or delete a file or a storage object. The one admin call below is sent as an
 * ordinary learner and must be refused before it reaches the storage layer.
 */
@SpringBootTest
@ActiveProfiles("test")
@ContextConfiguration(initializers = PostgresTestDatabase.class)
@TestPropertySource(properties = "spring.security.mode=secure")
@DisplayName("Phase 6: Image Access Regression")
public class Phase6ImageAccessRegressionBDDTest {

    private static final Path SIGNS_ROOT = Path.of("public", "images", "signs");

    @Autowired
    private WebApplicationContext context;
    @Autowired
    private UserRepository userRepository;

    private MockMvc mockMvc;
    private Long learnerId;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @AfterEach
    void cleanUp() {
        if (learnerId != null) {
            userRepository.deleteById(learnerId);
        }
    }

    @Test
    @DisplayName("Scenario: Public media follows the current public access contract")
    void existingPublicSignImageIsServedWithoutAuthentication() throws Exception {
        // Given: a sign image that already exists in the public image folder
        Path image = firstSignImage();
        String relative = SIGNS_ROOT.relativize(image).toString().replace('\\', '/');
        String url = "/images/signs/" + UriUtils.encodePath(relative, StandardCharsets.UTF_8);

        // When: an anonymous visitor requests it
        MvcResult result = mockMvc.perform(get(java.net.URI.create(url))).andReturn();

        // Then: it is served as an image, with the same bytes as the file on disk
        assertThat(result.getResponse().getStatus()).as(url).isEqualTo(200);
        assertThat(result.getResponse().getContentType()).startsWith("image/");
        assertThat(result.getResponse().getContentAsByteArray()).isEqualTo(Files.readAllBytes(image));
    }

    @Test
    @DisplayName("Scenario: Media outside the public image folders needs authentication")
    void imagePathsOutsideThePublicFoldersAreNotPublic() throws Exception {
        // When/Then: an anonymous visitor asking for an image folder that is not public is refused
        mockMvc.perform(get("/images/private/" + UUID.randomUUID() + ".png"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Scenario: Private media administration requires proper authorization")
    void mediaAdministrationIsRefusedToVisitorsAndLearners() throws Exception {
        // Given: a request to delete a lesson media asset
        String adminMediaUrl = "/api/admin/lessons/media/" + Long.MAX_VALUE;

        // When/Then: an anonymous visitor is rejected as unauthenticated
        mockMvc.perform(delete(adminMediaUrl)).andExpect(status().isUnauthorized());

        // And: an ordinary learner is rejected as unauthorized
        learnerId = TestUsers.create(userRepository);
        User learner = userRepository.findById(learnerId).orElseThrow();
        mockMvc.perform(delete(adminMediaUrl).with(authentication(
                        new UsernamePasswordAuthenticationToken(learner, null, learner.getAuthorities()))))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Scenario: Missing media is handled safely")
    void missingImageReturnsNotFoundWithoutLeakingPaths() throws Exception {
        // When: a nonexistent image is requested
        MvcResult result = mockMvc.perform(get("/images/signs/missing-" + UUID.randomUUID() + ".png")
                        .accept(MediaType.ALL))
                .andReturn();

        // Then: the answer is 404 and nothing about the server's folders or credentials appears
        assertThat(result.getResponse().getStatus()).isEqualTo(404);
        String body = result.getResponse().getContentAsString();
        assertThat(body).doesNotContain("public/images", "public\\images", "file:", "C:\\", "Exception", "secret");
    }

    @Test
    @DisplayName("Scenario: Path traversal cannot read files outside the image folder")
    void traversalOutOfTheImageFolderIsRejected() throws Exception {
        // When: a request tries to climb out of the signs folder to a project file
        MvcResult result = mockMvc.perform(get("/images/signs/..%2f..%2f..%2fpom.xml")).andReturn();

        // Then: it is refused and no project file content is returned
        assertThat(result.getResponse().getStatus()).isBetween(400, 404);
        assertThat(result.getResponse().getContentAsString()).doesNotContain("<project", "<artifactId>");
    }

    private static Path firstSignImage() throws IOException {
        try (Stream<Path> files = Files.walk(SIGNS_ROOT)) {
            return files.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().toLowerCase().endsWith(".png"))
                    .sorted()
                    .findFirst()
                    .orElseThrow(() -> new AssertionError("No sign image found under " + SIGNS_ROOT.toAbsolutePath()));
        }
    }
}
