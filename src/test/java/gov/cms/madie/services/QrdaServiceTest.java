package gov.cms.madie.services;

import tools.jackson.core.JsonGenerator;
import tools.jackson.databind.DatabindException;
import tools.jackson.databind.ObjectMapper;
import gov.cms.madie.Exceptions.QrdaServiceException;
import gov.cms.madie.dto.qrda.QrdaDTO;
import gov.cms.madie.dto.qrda.QrdaExportResponseDto;
import gov.cms.madie.dto.qrda.QrdaReportDTO;
import gov.cms.madie.dto.SourceDataCriteria;
import gov.cms.madie.dto.qrda.QrdaRequestDTO;
import gov.cms.madie.models.common.ModelType;
import gov.cms.madie.models.cqm.CqmMeasure;
import gov.cms.madie.models.dto.TranslatedLibrary;
import gov.cms.madie.models.measure.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.List;
import java.util.Map;

import static org.hamcrest.CoreMatchers.containsString;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class QrdaServiceTest {

  @Mock CqmMeasureMapper mapper;
  @Mock TranslationServiceClient translationServiceClient;
  @Mock QrdaClient client;
  @Mock ObjectMapper objectMapper = new ObjectMapper();
  @InjectMocks QrdaService qrdaService;
  private QdmMeasure qdmMeasure;

  @BeforeEach
  void setUp() {
    qdmMeasure =
        QdmMeasure.builder()
            .id("testId")
            .measureName("Measure1")
            .cqlLibraryName("MeasureLib1")
            .ecqmTitle("MLib1")
            .model(ModelType.QDM_5_6.getValue())
            .measurementPeriodStart(Date.from(Instant.now()))
            .measurementPeriodEnd(Date.from(Instant.now().plus(365, ChronoUnit.DAYS)))
            .testCases(List.of(TestCase.builder().id("1").name("testcase").build()))
            .cql("test cql")
            .build();
  }

  @Test
  void convertToCqmMeasure() throws Exception {
    CqmMeasure cqmMeasure = CqmMeasure.builder().id("1").description("test").build();
    when(translationServiceClient.getTranslatedLibraries(
            any(String.class), any(String.class), anyBoolean()))
        .thenReturn(List.of(TranslatedLibrary.builder().build()));
    when(translationServiceClient.getRelevantDataElements(any(QdmMeasure.class), any(String.class)))
        .thenReturn(List.of(SourceDataCriteria.builder().build()));

    when(mapper.measureToCqmMeasure(any(QdmMeasure.class), any(List.class), any()))
        .thenReturn(cqmMeasure);

    when(objectMapper.writeValueAsString(any(CqmMeasure.class))).thenReturn(cqmMeasure.toString());

    ArgumentCaptor<QrdaDTO> captor = ArgumentCaptor.forClass(QrdaDTO.class);
    List<QrdaReportDTO> qrdaExport =
        List.of(QrdaReportDTO.builder().qrda("qrda").filename("1_test").report("report").build());
    QrdaExportResponseDto clientResponse =
        QrdaExportResponseDto.builder()
            .summaryReport("summaryReport")
            .individualReports(qrdaExport)
            .build();
    when(client.getQRDA(captor.capture(), eq("testToken"), eq("testId")))
        .thenReturn(clientResponse);

    QrdaExportResponseDto result =
        qrdaService.generateQrda(QrdaRequestDTO.builder().measure(qdmMeasure).build(), "testToken");

    QrdaDTO dto = captor.getValue();
    assertTrue(dto.getMeasure().contains("test"));
    assertFalse(dto.getTestCases().isEmpty());
    assertEquals(1, dto.getTestCases().size());
    assertTrue(dto.getOptions() instanceof Map<?, ?>);
    Map<String, Object> options = (Map<String, Object>) dto.getOptions();
    assertEquals(3, options.size());
    assertTrue(options.containsKey("start_time"));
    assertTrue(options.containsKey("end_time"));
    assertEquals("HQR_IQR", options.get("submission_program"));
    assertEquals(1, dto.getSourceDataCriteria().size());
    assertEquals(1, result.getIndividualReports().size());
    assertEquals(clientResponse.getIndividualReports(), result.getIndividualReports());
    assertEquals(clientResponse.getSummaryReport(), result.getSummaryReport());
  }

  @Test
  void supplementsDiagnosisQrdaFieldsWithoutChangingExistingValues() throws Exception {
    String patientJson =
        """
        {"dataElements":[
          {"_type":"QDM::Diagnosis","authorDatetime":"2024-01-01T00:00:00.000Z","prevalencePeriod":null},
          {"_type":"QDM::Diagnosis","prevalencePeriod":{"low":"2024-02-01T00:00:00.000Z"},"effectiveTime":{"low":"existing"},"status":"active"},
          {"_type":"QDM::Diagnosis","prevalencePeriod":{"high":"2024-03-01T00:00:00.000Z"},"status":"completed"},
          {"_type":"QDM::EncounterPerformed","authorDatetime":"2024-04-01T00:00:00.000Z"}
        ]}
        """;
    String wrappedPatientJson =
        """
        {"qdmPatient":{"dataElements":[{"_type":"QDM::Diagnosis"}]}}
        """;
    qdmMeasure.setTestCases(
        List.of(
            TestCase.builder().json(patientJson).build(),
            TestCase.builder().json(wrappedPatientJson).build()));
    CqmMeasure cqmMeasure = CqmMeasure.builder().id("1").description("test").build();
    when(translationServiceClient.getTranslatedLibraries(
            any(String.class), any(String.class), anyBoolean()))
        .thenReturn(List.of(TranslatedLibrary.builder().build()));
    when(translationServiceClient.getRelevantDataElements(any(QdmMeasure.class), any(String.class)))
        .thenReturn(List.of());
    when(mapper.measureToCqmMeasure(any(QdmMeasure.class), any(List.class), any()))
        .thenReturn(cqmMeasure);
    when(objectMapper.writeValueAsString(any(CqmMeasure.class))).thenReturn(cqmMeasure.toString());
    when(client.getQRDA(any(QrdaDTO.class), eq("testToken"), eq("testId")))
        .thenReturn(
            QrdaExportResponseDto.builder()
                .individualReports(List.of(QrdaReportDTO.builder().qrda("qrda").build()))
                .build());
    ArgumentCaptor<QrdaDTO> captor = ArgumentCaptor.forClass(QrdaDTO.class);

    qrdaService.generateQrda(QrdaRequestDTO.builder().measure(qdmMeasure).build(), "testToken");

    verify(client).getQRDA(captor.capture(), eq("testToken"), eq("testId"));
    org.json.JSONObject exportedPatient =
        new org.json.JSONObject(captor.getValue().getTestCases().get(0).getJson());
    org.json.JSONArray dataElements = exportedPatient.getJSONArray("dataElements");
    org.json.JSONObject diagnosisWithoutPeriod = dataElements.getJSONObject(0);
    assertTrue(diagnosisWithoutPeriod.has("effectiveTime"));
    assertTrue(diagnosisWithoutPeriod.isNull("effectiveTime"));
    assertTrue(diagnosisWithoutPeriod.has("status"));
    assertTrue(diagnosisWithoutPeriod.isNull("status"));
    assertEquals("2024-01-01T00:00:00.000Z", diagnosisWithoutPeriod.getString("authorDatetime"));
    assertTrue(diagnosisWithoutPeriod.isNull("prevalencePeriod"));
    assertEquals(
        "existing", dataElements.getJSONObject(1).getJSONObject("effectiveTime").getString("low"));
    assertEquals("active", dataElements.getJSONObject(1).getString("status"));
    assertTrue(dataElements.getJSONObject(2).has("effectiveTime"));
    assertTrue(dataElements.getJSONObject(2).isNull("effectiveTime"));
    assertEquals("completed", dataElements.getJSONObject(2).getString("status"));
    assertFalse(dataElements.getJSONObject(3).has("effectiveTime"));
    assertFalse(dataElements.getJSONObject(3).has("status"));
    org.json.JSONObject wrappedDiagnosis =
        new org.json.JSONObject(captor.getValue().getTestCases().get(1).getJson())
            .getJSONObject("qdmPatient")
            .getJSONArray("dataElements")
            .getJSONObject(0);
    assertTrue(wrappedDiagnosis.has("effectiveTime"));
    assertTrue(wrappedDiagnosis.has("status"));
    org.json.JSONObject originalDiagnosis =
        new org.json.JSONObject(qdmMeasure.getTestCases().get(0).getJson())
            .getJSONArray("dataElements")
            .getJSONObject(0);
    assertFalse(originalDiagnosis.has("effectiveTime"));
    assertFalse(originalDiagnosis.has("status"));
  }

  @Test
  void convertToCqmMeasureThrowsException() throws Exception {
    CqmMeasure cqmMeasure = CqmMeasure.builder().id("1").description("test").build();
    when(translationServiceClient.getTranslatedLibraries(
            any(String.class), any(String.class), anyBoolean()))
        .thenReturn(List.of(TranslatedLibrary.builder().build()));
    when(translationServiceClient.getRelevantDataElements(any(QdmMeasure.class), any(String.class)))
        .thenReturn(List.of(SourceDataCriteria.builder().build()));

    when(mapper.measureToCqmMeasure(any(QdmMeasure.class), any(List.class), any()))
        .thenReturn(cqmMeasure);

    when(objectMapper.writeValueAsString(any(CqmMeasure.class)))
        .thenThrow(DatabindException.from((JsonGenerator) null, "error"));

    Exception ex =
        assertThrows(
            QrdaServiceException.class,
            () ->
                qrdaService.generateQrda(
                    QrdaRequestDTO.builder().measure(qdmMeasure).build(), "testToken"),
            "Problem mapping the measure for QRDA generation");
    assertThat(ex.getMessage(), containsString("Problem mapping the measure for QRDA generation"));
  }
}
