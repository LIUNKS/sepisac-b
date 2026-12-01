package com.sepisac.backend.service;

import com.sepisac.backend.dto.ProjectCreateDTO;
import com.sepisac.backend.dto.ProjectResponseDTO;
import com.sepisac.backend.dto.ProjectUpdateDTO;
import com.sepisac.backend.model.CompanyEntity;
import com.sepisac.backend.model.ProjectEntity;
import com.sepisac.backend.model.QuotationEntity;
import com.sepisac.backend.repository.CompanyRepository;
import com.sepisac.backend.repository.ProjectRepository;
import com.sepisac.backend.repository.QuotationRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("ProjectService Unit Tests - Facturación Automática al Completar")
class ProjectServiceTest {

    @Mock
    private ProjectRepository projectRepository;

    @Mock
    private CompanyRepository companyRepository;

    @Mock
    private QuotationRepository quotationRepository;

    @Mock
    private ProjectExecutionService projectExecutionService;

    @Mock
    private InvoiceService invoiceService;

    @InjectMocks
    private ProjectService projectService;

    private UUID companyId;
    private UUID quotationId;
    private UUID projectId;
    private CompanyEntity testCompany;
    private QuotationEntity testQuotation;
    private ProjectEntity testProject;

    @BeforeEach
    void setUp() {
        companyId = UUID.randomUUID();
        quotationId = UUID.randomUUID();
        projectId = UUID.randomUUID();

        testCompany = new CompanyEntity();
        testCompany.setId(companyId);
        testCompany.setBusinessName("SEPI S.A.C.");

        testQuotation = new QuotationEntity();
        testQuotation.setId(quotationId);
        testQuotation.setCompany(testCompany);
        testQuotation.setQuotationNumber("COT-2026-100");
        testQuotation.setClientName("Minera Las Bambas");
        testQuotation.setCurrency("PEN");
        testQuotation.setTotalAmount(new BigDecimal("18500.00"));
        testQuotation.setStatus("APROBADA");

        testProject = new ProjectEntity();
        testProject.setId(projectId);
        testProject.setCompany(testCompany);
        testProject.setQuotation(testQuotation);
        testProject.setCode("PRJ-COT-2026-100");
        testProject.setTitle("Montaje Industrial");
        testProject.setClientName("Minera Las Bambas");
        testProject.setStatus("EN_PROCESO");
    }

    @Test
    @DisplayName("updateProject debe generar factura automáticamente al pasar de EN_PROCESO a COMPLETADO")
    void shouldTriggerAutoInvoiceWhenUpdateProjectTransitionsToCompletado() {
        when(projectRepository.findById(projectId)).thenReturn(Optional.of(testProject));
        when(projectRepository.save(any(ProjectEntity.class))).thenAnswer(i -> i.getArgument(0));

        ProjectUpdateDTO updateDTO = new ProjectUpdateDTO();
        updateDTO.setStatus("COMPLETADO");

        ProjectResponseDTO result = projectService.updateProject(projectId, updateDTO);

        assertThat(result.getStatus()).isEqualTo("COMPLETADO");
        verify(invoiceService).createInvoiceForCompletedProject(testProject);
    }

    @Test
    @DisplayName("updateProject no debe generar factura si el proyecto ya estaba COMPLETADO")
    void shouldNotTriggerAutoInvoiceWhenProjectAlreadyCompletado() {
        testProject.setStatus("COMPLETADO");
        when(projectRepository.findById(projectId)).thenReturn(Optional.of(testProject));
        when(projectRepository.save(any(ProjectEntity.class))).thenAnswer(i -> i.getArgument(0));

        ProjectUpdateDTO updateDTO = new ProjectUpdateDTO();
        updateDTO.setTitle("Montaje Industrial Actualizado");
        updateDTO.setStatus("COMPLETADO");

        ProjectResponseDTO result = projectService.updateProject(projectId, updateDTO);

        assertThat(result.getStatus()).isEqualTo("COMPLETADO");
        verify(invoiceService, never()).createInvoiceForCompletedProject(any());
    }

    @Test
    @DisplayName("updateProject no debe generar factura cuando cambia a CANCELADO")
    void shouldNotTriggerAutoInvoiceWhenTransitioningToCancelado() {
        testProject.setStatus("PENDIENTE");
        when(projectRepository.findById(projectId)).thenReturn(Optional.of(testProject));
        when(projectRepository.save(any(ProjectEntity.class))).thenAnswer(i -> i.getArgument(0));

        ProjectUpdateDTO updateDTO = new ProjectUpdateDTO();
        updateDTO.setStatus("CANCELADO");

        ProjectResponseDTO result = projectService.updateProject(projectId, updateDTO);

        assertThat(result.getStatus()).isEqualTo("CANCELADO");
        verify(invoiceService, never()).createInvoiceForCompletedProject(any());
    }

    @Test
    @DisplayName("createProject con estado COMPLETADO debe disparar facturación automática")
    void shouldTriggerAutoInvoiceWhenCreatingProjectAsCompletado() {
        ProjectCreateDTO createDTO = new ProjectCreateDTO();
        createDTO.setCompanyId(companyId);
        createDTO.setQuotationId(quotationId);
        createDTO.setCode("PRJ-COT-2026-100");
        createDTO.setTitle("Montaje Industrial");
        createDTO.setClientName("Minera Las Bambas");
        createDTO.setStatus("COMPLETADO");

        when(projectRepository.existsByCompanyIdAndCode(companyId, "PRJ-COT-2026-100")).thenReturn(false);
        when(companyRepository.findById(companyId)).thenReturn(Optional.of(testCompany));
        when(quotationRepository.findById(quotationId)).thenReturn(Optional.of(testQuotation));
        when(projectRepository.save(any(ProjectEntity.class))).thenAnswer(i -> {
            ProjectEntity p = i.getArgument(0);
            p.setId(projectId);
            return p;
        });

        ProjectResponseDTO result = projectService.createProject(createDTO);

        assertThat(result.getStatus()).isEqualTo("COMPLETADO");
        verify(invoiceService).createInvoiceForCompletedProject(any(ProjectEntity.class));
    }
}
