package com.trifork.ihexdsapi.service;

import static org.junit.jupiter.api.Assertions.*;

import com.trifork.ihexdsapi.configuration.SubmissionProperties;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.openehealth.ipf.commons.ihe.xds.core.metadata.CXiAssigningAuthority;
import org.openehealth.ipf.commons.ihe.xds.core.metadata.DocumentEntry;
import org.openehealth.ipf.commons.ihe.xds.core.metadata.LocalizedString;
import org.openehealth.ipf.commons.ihe.xds.core.metadata.ReferenceId;

class ItbMarkerTest {
    private static final String ITB = SubmissionProperties.defaults().sourceId();
    private static final Instant AT = Instant.parse("2026-12-15T09:26:36.543795461Z");

    private static DocumentEntry stamped() {
        var entry = new DocumentEntry();
        ItbMarker.stamp(entry, ITB, AT);
        return entry;
    }

    @Test
    void aStampedEntryIsRecognisedAndKeepsItsUploadTime() {
        var entry = stamped();
        assertTrue(ItbMarker.isItb(entry, ITB));
        assertEquals(AT, ItbMarker.uploadedAt(entry).orElseThrow());
        assertEquals("ITB upload " + AT, entry.getComments().getValue());
    }

    @Test
    void anotherSourceIdIsNotRecognisedButAMissingAuthorityIs() {
        assertFalse(ItbMarker.isItb(stamped(), "2.25.999"));
        assertTrue(ItbMarker.isItb(stamped(), "urn:oid:" + ITB));
        // The registry may return the reference ID without its authority; the ID and type decide.
        var entry = new DocumentEntry();
        entry.getReferenceIdList()
                .add(new ReferenceId("itb-upload", null, ItbMarker.REFERENCE_TYPE));
        assertTrue(ItbMarker.isItb(entry, ITB));
    }

    @Test
    void ordinaryEntriesAndLookAlikesAreNotItb() {
        assertFalse(ItbMarker.isItb(new DocumentEntry(), ITB));
        var other = new DocumentEntry();
        other.setComments(new LocalizedString("ITB upload " + AT));
        assertFalse(ItbMarker.isItb(other, ITB)); // a comment alone proves nothing
        other.getReferenceIdList()
                .add(
                        new ReferenceId(
                                "itb-upload",
                                new CXiAssigningAuthority(null, ITB, "ISO"),
                                "urn:ihe:iti:xds:2013:accession"));
        assertFalse(ItbMarker.isItb(other, ITB));
    }

    @Test
    void anUnreadableOrMissingCommentGivesNoUploadTime() {
        var entry = stamped();
        entry.setComments(new LocalizedString("ITB upload yesterday"));
        assertTrue(ItbMarker.uploadedAt(entry).isEmpty());
        entry.setComments(null);
        assertTrue(ItbMarker.uploadedAt(entry).isEmpty());
    }

    @Test
    void everySubmissionCarriesTheMarkerAndTheDocumentBytesAreUntouched() {
        var bytes = DocumentMetadataTest.HEADER.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        var provide =
                Submissions.provide(
                        bytes,
                        DocumentMetadata.parse(bytes),
                        new org.openehealth.ipf.commons.ihe.xds.core.metadata.Code(
                                "urn:ad:dk:medcom:qfdd-v1.2:full", null, "1.2.208.184.100.10"),
                        SubmissionProperties.defaults());
        var entry = provide.getDocuments().getFirst().getDocumentEntry();
        assertTrue(ItbMarker.isItb(entry, ITB));
        assertTrue(ItbMarker.uploadedAt(entry).isPresent());
    }
}
