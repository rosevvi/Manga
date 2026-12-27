package com.manga.agent.generation;

import com.manga.agent.application.CreativeEventService;
import com.manga.agent.domain.CreativeRunStatus;
import com.manga.entity.CreativeArtifact;
import com.manga.entity.CreativeRun;
import com.manga.entity.GenerationJob;
import com.manga.entity.GenerationMediaObject;
import com.manga.repository.CreativeRunRepository;
import com.manga.repository.CreativeStepRepository;
import com.manga.repository.GenerationJobRepository;
import com.manga.repository.GenerationMediaObjectRepository;
import com.manga.service.ProjectAssetService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Duration;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AssetImagePublicationTests {
    @Mock GenerationJobRepository jobs;
    @Mock CreativeRunRepository runs;
    @Mock CreativeStepRepository steps;
    @Mock CreativeEventService events;
    @Mock GenerationProperties properties;
    @Mock GenerationMediaObjectRepository media;
    @Mock ProjectAssetService assets;
    @InjectMocks GenerationJobService service;

    private final GenerationJob job = GenerationJob.builder()
            .id(1L).jobId("job").runId("run").stepId("step").projectId(7L)
            .status(GenerationJobStatus.MATERIALIZING).ownerEpoch(1L)
            .leaseUntil(LocalDateTime.now().plusMinutes(1)).build();

    @BeforeEach
    void setUp() {
        when(runs.lockByRunId("run")).thenReturn(CreativeRun.builder().status(CreativeRunStatus.WAITING).build());
        when(jobs.lock("job")).thenReturn(job);
        when(media.lock(2L)).thenReturn(GenerationMediaObject.builder().jobId("job").ownerEpoch(1L)
                .status(GenerationMediaStatus.PENDING).url("/asset.png").build());
        when(properties.pollInterval()).thenReturn(Duration.ofSeconds(1));
    }

    private void publishImage() {
        doAnswer(invocation -> {
            invocation.<CreativeArtifact>getArgument(0).setId(3L);
            return null;
        }).when(jobs).createArtifact(any());
        service.materialized(job, 2L, 1024, "digest");
        assertThat(job.getStatus()).isEqualTo(GenerationJobStatus.SUCCEEDED);
    }

    @Test
    void assetImageBecomesCurrentOnSuccessWithoutOpeningTheEditor() {
        job.setTargetVisualId(21L);
        publishImage();
        verify(assets).publishCurrent(eq(7L), eq(21L), eq(3L), anyString());
    }

    @Test
    void cancelledGenerationLeavesThePreviousVersionInPlace() {
        job.setTargetVisualId(21L);
        job.setCancelRequested(true);
        service.materialized(job, 2L, 1024, "digest");
        assertThat(job.getStatus()).isEqualTo(GenerationJobStatus.CANCELLED);
        verify(jobs, never()).createArtifact(any());
        verifyNoInteractions(assets);
    }
}
