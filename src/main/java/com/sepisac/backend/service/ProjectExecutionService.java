package com.sepisac.backend.service;

import com.sepisac.backend.dto.*;
import com.sepisac.backend.exception.BusinessRuleException;
import com.sepisac.backend.exception.ResourceNotFoundException;
import com.sepisac.backend.model.*;
import com.sepisac.backend.repository.*;
import com.sepisac.backend.security.UserPrincipal;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class ProjectExecutionService {

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(ProjectExecutionService.class);
    private static final Set<String> ALLOWED_STATUSES = Set.of("PENDIENTE", "EN_PROCESO", "COMPLETADO", "CANCELADO");
    private static final java.util.Map<String, String> SERVICE_TYPE_LABELS = java.util.Map.of(
            "MANTENIMIENTO_PREVENTIVO", "Mantenimiento Preventivo",
            "MANTENIMIENTO_CORRECTIVO", "Mantenimiento Correctivo",
            "MANTENIMIENTO_CALDERAS", "Mantenimiento de Calderas",
            "FABRICACION_MONTAJE", "Fabricación y Montaje",
            "SOLDADURA_ESTRUCTURAL", "Soldadura Estructural",
            "TORNEADO_EJES", "Torneado de Ejes",
            "MECANIZADO_GENERAL", "Mecanizado General",
            "OVERHAUL_REDUCTORES", "Overhaul de Reductores",
            "MANTENIMIENTO", "Mantenimiento General"
    );

    private final ProjectRepository projectRepository;
    private final QuotationRepository quotationRepository;
    private final QuotationDetailRepository quotationDetailRepository;
    private final InventoryItemRepository inventoryItemRepository;
    private final InventoryMovementRepository inventoryMovementRepository;
    private final MachineryEquipmentRepository machineryEquipmentRepository;
    private final EmployeeRepository employeeRepository;
    private final ProjectAssignmentRepository projectAssignmentRepository;
    private final ProjectMachineryAssignmentRepository projectMachineryAssignmentRepository;
    private final ProjectInventoryConsumptionRepository projectInventoryConsumptionRepository;
    private final UserRepository userRepository;
    private final PurchaseOrderService purchaseOrderService;
    private final QuotationLaborRequirementRepository quotationLaborRequirementRepository;
    private final InvoiceService invoiceService;

    @Autowired
    public ProjectExecutionService(
            ProjectRepository projectRepository,
            QuotationRepository quotationRepository,
            QuotationDetailRepository quotationDetailRepository,
            InventoryItemRepository inventoryItemRepository,
            InventoryMovementRepository inventoryMovementRepository,
            MachineryEquipmentRepository machineryEquipmentRepository,
            EmployeeRepository employeeRepository,
            ProjectAssignmentRepository projectAssignmentRepository,
            ProjectMachineryAssignmentRepository projectMachineryAssignmentRepository,
            ProjectInventoryConsumptionRepository projectInventoryConsumptionRepository,
            @Autowired(required = false) UserRepository userRepository,
            @Autowired(required = false) @org.springframework.context.annotation.Lazy PurchaseOrderService purchaseOrderService,
            @Autowired(required = false) QuotationLaborRequirementRepository quotationLaborRequirementRepository,
            @Autowired(required = false) InvoiceService invoiceService) {
        this.projectRepository = projectRepository;
        this.quotationRepository = quotationRepository;
        this.quotationDetailRepository = quotationDetailRepository;
        this.inventoryItemRepository = inventoryItemRepository;
        this.inventoryMovementRepository = inventoryMovementRepository;
        this.machineryEquipmentRepository = machineryEquipmentRepository;
        this.employeeRepository = employeeRepository;
        this.projectAssignmentRepository = projectAssignmentRepository;
        this.projectMachineryAssignmentRepository = projectMachineryAssignmentRepository;
        this.projectInventoryConsumptionRepository = projectInventoryConsumptionRepository;
        this.userRepository = userRepository;
        this.purchaseOrderService = purchaseOrderService;
        this.quotationLaborRequirementRepository = quotationLaborRequirementRepository;
        this.invoiceService = invoiceService;
    }

    public ProjectExecutionService(
            ProjectRepository projectRepository,
            QuotationRepository quotationRepository,
            QuotationDetailRepository quotationDetailRepository,
            InventoryItemRepository inventoryItemRepository,
            InventoryMovementRepository inventoryMovementRepository,
            MachineryEquipmentRepository machineryEquipmentRepository,
            EmployeeRepository employeeRepository,
            ProjectAssignmentRepository projectAssignmentRepository,
            ProjectMachineryAssignmentRepository projectMachineryAssignmentRepository,
            ProjectInventoryConsumptionRepository projectInventoryConsumptionRepository,
            UserRepository userRepository,
            PurchaseOrderService purchaseOrderService,
            QuotationLaborRequirementRepository quotationLaborRequirementRepository) {
        this(projectRepository, quotationRepository, quotationDetailRepository, inventoryItemRepository,
             inventoryMovementRepository, machineryEquipmentRepository, employeeRepository,
             projectAssignmentRepository, projectMachineryAssignmentRepository,
             projectInventoryConsumptionRepository, userRepository, purchaseOrderService,
             quotationLaborRequirementRepository, null);
    }

    public ProjectExecutionService(
            ProjectRepository projectRepository,
            QuotationRepository quotationRepository,
            QuotationDetailRepository quotationDetailRepository,
            InventoryItemRepository inventoryItemRepository,
            InventoryMovementRepository inventoryMovementRepository,
            MachineryEquipmentRepository machineryEquipmentRepository,
            EmployeeRepository employeeRepository,
            ProjectAssignmentRepository projectAssignmentRepository,
            ProjectMachineryAssignmentRepository projectMachineryAssignmentRepository,
            ProjectInventoryConsumptionRepository projectInventoryConsumptionRepository,
            UserRepository userRepository,
            PurchaseOrderService purchaseOrderService) {
        this(projectRepository, quotationRepository, quotationDetailRepository, inventoryItemRepository,
             inventoryMovementRepository, machineryEquipmentRepository, employeeRepository,
             projectAssignmentRepository, projectMachineryAssignmentRepository,
             projectInventoryConsumptionRepository, userRepository, purchaseOrderService, null, null);
    }

    public ProjectExecutionService(
            ProjectRepository projectRepository,
            QuotationRepository quotationRepository,
            QuotationDetailRepository quotationDetailRepository,
            InventoryItemRepository inventoryItemRepository,
            InventoryMovementRepository inventoryMovementRepository,
            MachineryEquipmentRepository machineryEquipmentRepository,
            EmployeeRepository employeeRepository,
            ProjectAssignmentRepository projectAssignmentRepository,
            ProjectMachineryAssignmentRepository projectMachineryAssignmentRepository,
            ProjectInventoryConsumptionRepository projectInventoryConsumptionRepository,
            UserRepository userRepository) {
        this(projectRepository, quotationRepository, quotationDetailRepository, inventoryItemRepository,
             inventoryMovementRepository, machineryEquipmentRepository, employeeRepository,
             projectAssignmentRepository, projectMachineryAssignmentRepository,
             projectInventoryConsumptionRepository, userRepository, null, null, null);
    }

    @Transactional(rollbackFor = Exception.class)
    public ProjectResponseDTO createProjectFromQuotation(UUID quotationId) {
        QuotationEntity quotation = quotationRepository.findById(quotationId)
                .orElseThrow(() -> new ResourceNotFoundException("Cotización no encontrada con ID: " + quotationId));

        if (!"APROBADA".equalsIgnoreCase(quotation.getStatus())) {
            throw new BusinessRuleException("Solo se pueden crear proyectos a partir de cotizaciones aprobadas. Estado actual: " + quotation.getStatus());
        }

        // Inspeccionar requerimientos/detalles de la cotización para preparar entorno
        List<QuotationDetailEntity> quotationDetails = quotationDetailRepository.findByQuotationId(quotationId);

        String code = "PRJ-" + quotation.getQuotationNumber();
        if (projectRepository.existsByCompanyIdAndCode(quotation.getCompany().getId(), code)) {
            code = code + "-" + UUID.randomUUID().toString().substring(0, 5).toUpperCase();
        }

        ProjectEntity project = new ProjectEntity();
        project.setCompany(quotation.getCompany());
        project.setQuotation(quotation);
        project.setCode(code);
        project.setTitle(formatServiceTypeLabel(quotation.getServiceType()) + " - " + quotation.getClientName());
        project.setDescription("Proyecto generado automáticamente a partir de la cotización " + quotation.getQuotationNumber() + 
                (quotationDetails != null ? " con " + quotationDetails.size() + " ítems requeridos." : "."));
        project.setStatus("PENDIENTE");
        project.setClientName(quotation.getClientName());
        project.setStartDate(LocalDate.now());
        project.setEndDate(LocalDate.now().plusMonths(1));

        ProjectEntity savedProject = projectRepository.save(project);
        return mapToProjectDTO(savedProject);
    }

    @Transactional(rollbackFor = Exception.class)
    public ProjectResponseDTO updateProjectStatus(UUID id, ProjectStatusUpdateDTO updateDTO) {
        ProjectEntity project = projectRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Proyecto no encontrado con ID: " + id));

        String previousStatus = project.getStatus();
        String targetStatus = updateDTO.getStatus() != null ? updateDTO.getStatus().trim().toUpperCase() : "";
        if ("EN PROGRESO".equals(targetStatus)) {
            targetStatus = "EN_PROCESO";
        }
        if (!ALLOWED_STATUSES.contains(targetStatus)) {
            throw new IllegalArgumentException("Estado no permitido: " + updateDTO.getStatus() + ". Permitidos: " + ALLOWED_STATUSES);
        }

        if (!isInProgressStatus(previousStatus) && isInProgressStatus(targetStatus)) {
            validateProjectReadyToStart(project);
        }

        project.setStatus(targetStatus);
        ProjectEntity updated = projectRepository.save(project);
        if (!isCompletedStatus(previousStatus) && isCompletedStatus(targetStatus) && invoiceService != null) {
            invoiceService.createInvoiceForCompletedProject(updated);
        }
        return mapToProjectDTO(updated);
    }

    @Transactional(rollbackFor = Exception.class)
    public ProjectMachineryAssignmentResponseDTO assignMachinery(UUID projectId, ProjectMachineryAssignmentCreateDTO dto) {
        ProjectEntity project = projectRepository.findById(projectId)
                .orElseThrow(() -> new ResourceNotFoundException("Proyecto no encontrado con ID: " + projectId));

        MachineryEquipmentEntity machinery = machineryEquipmentRepository.findById(dto.getMachineryEquipmentId())
                .orElseThrow(() -> new ResourceNotFoundException("Maquinaria no encontrada con ID: " + dto.getMachineryEquipmentId()));

        if ("EN_MANTENIMIENTO".equalsIgnoreCase(machinery.getStatus()) || "EN_USO".equalsIgnoreCase(machinery.getStatus())) {
            throw new IllegalArgumentException("La maquinaria '" + machinery.getName() + "' no está disponible para asignación. Estado actual: " + machinery.getStatus());
        }

        if (project.getQuotation() != null) {
            int budgetedMachinery = loadEquipmentRequirements(project).size();
            int activeAssignedMachinery = countActiveMachineryAssignments(projectId);
            if (budgetedMachinery == 0) {
                throw new BusinessRuleException("La cotización vinculada no presupuesta maquinaria ni equipos (0 equipos). No se puede asignar maquinaria fuera del presupuesto.");
            }
            if (activeAssignedMachinery >= budgetedMachinery) {
                throw new BusinessRuleException("Límite de maquinaria alcanzado según cotización: se presupuestaron "
                        + budgetedMachinery + " equipo(s) y ya hay " + activeAssignedMachinery
                        + " asignado(s). Libere un equipo si desea realizar un reemplazo.");
            }
        }

        machinery.setStatus("EN_USO");
        machineryEquipmentRepository.save(machinery);

        ProjectMachineryAssignmentEntity assignment = new ProjectMachineryAssignmentEntity();
        assignment.setProject(project);
        assignment.setMachineryEquipment(machinery);
        assignment.setAssignedDate(dto.getAssignedDate() != null ? dto.getAssignedDate() : LocalDate.now());
        assignment.setReturnDate(dto.getReturnDate());
        assignment.setStatus("EN_USO");

        ProjectMachineryAssignmentEntity saved = projectMachineryAssignmentRepository.save(assignment);

        return new ProjectMachineryAssignmentResponseDTO(
                saved.getId(),
                project.getId(),
                machinery.getId(),
                machinery.getCode(),
                machinery.getName(),
                saved.getAssignedDate(),
                saved.getReturnDate(),
                saved.getStatus()
        );
    }

    @Transactional(rollbackFor = Exception.class)
    public ProjectInventoryConsumptionResponseDTO consumeInventory(UUID projectId, ProjectInventoryConsumptionCreateDTO dto, UserPrincipal currentUser) {
        ProjectEntity project = projectRepository.findById(projectId)
                .orElseThrow(() -> new ResourceNotFoundException("Proyecto no encontrado con ID: " + projectId));

        InventoryItemEntity item = inventoryItemRepository.findById(dto.getInventoryItemId())
                .orElseThrow(() -> new ResourceNotFoundException("Ítem de inventario no encontrado con ID: " + dto.getInventoryItemId()));

        if (item.getStockQuantity() < dto.getQuantity()) {
            throw new BusinessRuleException("Stock insuficiente para el ítem: " + item.getName() + 
                    ". Stock actual: " + item.getStockQuantity() + ", requerido: " + dto.getQuantity());
        }

        // Descontar stock dinámicamente
        item.setStockQuantity(item.getStockQuantity() - dto.getQuantity());
        InventoryItemEntity updatedItem = inventoryItemRepository.save(item);

        // Registrar movimiento de auditoría tipo SALIDA
        InventoryMovementEntity movement = new InventoryMovementEntity();
        movement.setCompany(project.getCompany());
        movement.setInventoryItem(updatedItem);
        if (currentUser != null && userRepository != null) {
            userRepository.findById(currentUser.getId()).ifPresent(movement::setUser);
        }
        movement.setMovementType("SALIDA");
        movement.setQuantityChanged(dto.getQuantity());
        String reasonText = "Consumo en Proyecto " + project.getCode();
        if (dto.getReason() != null && !dto.getReason().trim().isEmpty()) {
            reasonText = reasonText + ": " + dto.getReason().trim();
        }
        movement.setReason(reasonText);
        inventoryMovementRepository.save(movement);

        // Registrar consumo en obra
        ProjectInventoryConsumptionEntity consumption = new ProjectInventoryConsumptionEntity();
        consumption.setProject(project);
        consumption.setInventoryItem(updatedItem);
        consumption.setQuantityConsumed(dto.getQuantity());
        consumption.setConsumptionDate(OffsetDateTime.now());

        ProjectInventoryConsumptionEntity saved = projectInventoryConsumptionRepository.save(consumption);

        // RN-P08: Post-consumption hook to evaluate critical items and auto-generate orders
        triggerAutoReplenishmentSafely(project.getCompany().getId(), currentUser != null ? currentUser.getId() : null);

        return new ProjectInventoryConsumptionResponseDTO(
                saved.getId(),
                project.getId(),
                updatedItem.getId(),
                updatedItem.getSku(),
                updatedItem.getName(),
                saved.getQuantityConsumed(),
                updatedItem.getStockQuantity(),
                saved.getConsumptionDate()
        );
    }

    private void triggerAutoReplenishmentSafely(UUID companyId, UUID userId) {
        if (purchaseOrderService != null) {
            try {
                purchaseOrderService.autoGenerateOrders(companyId, userId);
            } catch (Exception e) {
                log.warn("Fallo en auto-generación de órdenes tras consumo de inventario (no bloqueante): {}", e.getMessage());
            }
        }
    }

    @Transactional(rollbackFor = Exception.class)
    public List<ProjectInventoryConsumptionResponseDTO> consumeInventoryBatch(
            UUID projectId, List<ProjectInventoryConsumptionCreateDTO> items, UserPrincipal currentUser) {
        ProjectEntity project = projectRepository.findById(projectId)
                .orElseThrow(() -> new ResourceNotFoundException("Proyecto no encontrado con ID: " + projectId));

        // Validación previa atómica de stock para garantizar consistencia antes de descontar
        for (ProjectInventoryConsumptionCreateDTO dto : items) {
            InventoryItemEntity item = inventoryItemRepository.findById(dto.getInventoryItemId())
                    .orElseThrow(() -> new ResourceNotFoundException("Ítem no encontrado con ID: " + dto.getInventoryItemId()));
            if (item.getStockQuantity() < dto.getQuantity()) {
                throw new BusinessRuleException("Stock insuficiente para el ítem: " + item.getName() + 
                        ". Stock actual: " + item.getStockQuantity() + ", requerido: " + dto.getQuantity());
            }
        }

        List<ProjectInventoryConsumptionResponseDTO> responses = new ArrayList<>();
        for (ProjectInventoryConsumptionCreateDTO dto : items) {
            responses.add(consumeInventory(projectId, dto, currentUser));
        }
        return responses;
    }

    @Transactional(rollbackFor = Exception.class)
    public ProjectAssignmentResponseDTO assignEmployee(UUID projectId, ProjectAssignmentCreateDTO dto) {
        ProjectEntity project = projectRepository.findById(projectId)
                .orElseThrow(() -> new ResourceNotFoundException("Proyecto no encontrado con ID: " + projectId));

        EmployeeEntity employee = employeeRepository.findById(dto.getEmployeeId())
                .orElseThrow(() -> new ResourceNotFoundException("Empleado no encontrado con ID: " + dto.getEmployeeId()));

        List<ProjectAssignmentEntity> currentAssignments = projectAssignmentRepository.findByProjectId(projectId);
        List<ProjectAssignmentEntity> safeAssignments = currentAssignments != null ? currentAssignments : List.of();

        boolean alreadyAssigned = safeAssignments.stream()
                .filter(this::isActiveEmployeeAssignment)
                .anyMatch(a -> a.getEmployee() != null && employee.getId().equals(a.getEmployee().getId()));
        if (alreadyAssigned) {
            throw new BusinessRuleException("El empleado '" + employee.getFullName() + "' ya se encuentra asignado activamente a este proyecto.");
        }

        if (quotationLaborRequirementRepository != null && project.getQuotation() != null) {
            int budgetedEmployees = sumBudgetedEmployees(loadLaborRequirements(project));
            int activeAssignedEmployees = (int) safeAssignments.stream()
                    .filter(this::isActiveEmployeeAssignment)
                    .count();
            if (budgetedEmployees == 0) {
                throw new BusinessRuleException("La cotización vinculada no presupuesta personal (0 empleados). No se puede asignar personal fuera del presupuesto.");
            }
            if (activeAssignedEmployees >= budgetedEmployees) {
                throw new BusinessRuleException("Límite de personal alcanzado según cotización: se presupuestaron "
                        + budgetedEmployees + " empleado(s) y ya hay " + activeAssignedEmployees
                        + " asignado(s). Retire una asignación si desea realizar un reemplazo.");
            }
        }

        ProjectAssignmentEntity assignment = new ProjectAssignmentEntity();
        assignment.setProject(project);
        assignment.setEmployee(employee);
        assignment.setAssignedRole(dto.getAssignedRole());
        assignment.setAssignedDate(dto.getAssignedDate() != null ? dto.getAssignedDate() : LocalDate.now());
        assignment.setIsActive(true);

        ProjectAssignmentEntity saved = projectAssignmentRepository.save(assignment);

        return new ProjectAssignmentResponseDTO(
                saved.getId(),
                project.getId(),
                employee.getId(),
                employee.getFullName(),
                employee.getSpecialty(),
                saved.getAssignedRole(),
                saved.getAssignedDate(),
                saved.getIsActive()
        );
    }

    public static String normalizeProjectTitle(String title) {
        if (title == null || title.isBlank()) {
            return title;
        }
        String trimmed = title.trim();
        for (java.util.Map.Entry<String, String> entry : SERVICE_TYPE_LABELS.entrySet()) {
            String code = entry.getKey();
            String label = entry.getValue();
            if (trimmed.equals(code)) {
                return label;
            }
            String prefix = code + " - ";
            if (trimmed.startsWith(prefix)) {
                return label + " - " + trimmed.substring(prefix.length());
            }
        }
        return title;
    }

    private String formatServiceTypeLabel(String serviceType) {
        if (serviceType == null || serviceType.isBlank()) {
            return "Servicio General";
        }
        String trimmed = serviceType.trim();
        return SERVICE_TYPE_LABELS.getOrDefault(trimmed, trimmed);
    }

    private ProjectResponseDTO mapToProjectDTO(ProjectEntity project) {
        ProjectResponseDTO dto = new ProjectResponseDTO();
        dto.setId(project.getId());
        dto.setCompanyId(project.getCompany().getId());
        dto.setQuotationId(project.getQuotation().getId());
        dto.setCode(project.getCode());
        dto.setTitle(normalizeProjectTitle(project.getTitle()));
        dto.setDescription(project.getDescription());
        dto.setStatus(project.getStatus());
        dto.setStartDate(project.getStartDate());
        dto.setEndDate(project.getEndDate());
        dto.setClientName(project.getClientName());
        dto.setCreatedAt(project.getCreatedAt());
        dto.setUpdatedAt(project.getUpdatedAt());
        return dto;
    }

    public List<ProjectInventoryConsumptionResponseDTO> getInventoryConsumptions(UUID projectId) {
        return getInventoryConsumptions(projectId, null);
    }

    public List<ProjectMachineryAssignmentResponseDTO> getMachineryAssignments(UUID projectId) {
        return getMachineryAssignments(projectId, null);
    }

    public List<ProjectAssignmentResponseDTO> getEmployeeAssignments(UUID projectId) {
        return getEmployeeAssignments(projectId, null);
    }

    @Transactional(readOnly = true)
    public List<ProjectInventoryConsumptionResponseDTO> getInventoryConsumptions(UUID projectId, UserPrincipal currentUser) {
        ProjectEntity project = projectRepository.findById(projectId)
                .orElseThrow(() -> new ResourceNotFoundException("Proyecto no encontrado con ID: " + projectId));
        validateTenantAccess(project, currentUser);
        return projectInventoryConsumptionRepository.findByProjectId(projectId).stream()
                .map(this::mapToInventoryConsumptionDTO)
                .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public List<ProjectMachineryAssignmentResponseDTO> getMachineryAssignments(UUID projectId, UserPrincipal currentUser) {
        ProjectEntity project = projectRepository.findById(projectId)
                .orElseThrow(() -> new ResourceNotFoundException("Proyecto no encontrado con ID: " + projectId));
        validateTenantAccess(project, currentUser);
        return projectMachineryAssignmentRepository.findByProjectId(projectId).stream()
                .map(this::mapToMachineryAssignmentDTO)
                .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public List<ProjectAssignmentResponseDTO> getEmployeeAssignments(UUID projectId, UserPrincipal currentUser) {
        ProjectEntity project = projectRepository.findById(projectId)
                .orElseThrow(() -> new ResourceNotFoundException("Proyecto no encontrado con ID: " + projectId));
        validateTenantAccess(project, currentUser);
        return projectAssignmentRepository.findByProjectId(projectId).stream()
                .map(this::mapToAssignmentDTO)
                .collect(Collectors.toList());
    }

    @Transactional(rollbackFor = Exception.class)
    public void releaseMachineryAssignment(UUID projectId, UUID assignmentId, UserPrincipal currentUser) {
        ProjectEntity project = projectRepository.findById(projectId)
                .orElseThrow(() -> new ResourceNotFoundException("Proyecto no encontrado con ID: " + projectId));
        validateTenantAccess(project, currentUser);

        ProjectMachineryAssignmentEntity assignment = projectMachineryAssignmentRepository.findById(assignmentId)
                .orElseThrow(() -> new ResourceNotFoundException("Asignación de maquinaria no encontrada con ID: " + assignmentId));

        if (!assignment.getProject().getId().equals(projectId)) {
            throw new BusinessRuleException("La asignación no corresponde al proyecto indicado.");
        }

        MachineryEquipmentEntity machinery = assignment.getMachineryEquipment();
        if (machinery != null) {
            machinery.setStatus("DISPONIBLE");
            machineryEquipmentRepository.save(machinery);
        }

        projectMachineryAssignmentRepository.delete(assignment);
    }

    @Transactional(rollbackFor = Exception.class)
    public void removeEmployeeAssignment(UUID projectId, UUID assignmentId, UserPrincipal currentUser) {
        ProjectEntity project = projectRepository.findById(projectId)
                .orElseThrow(() -> new ResourceNotFoundException("Proyecto no encontrado con ID: " + projectId));
        validateTenantAccess(project, currentUser);

        ProjectAssignmentEntity assignment = projectAssignmentRepository.findById(assignmentId)
                .orElseThrow(() -> new ResourceNotFoundException("Asignación de empleado no encontrada con ID: " + assignmentId));

        if (!assignment.getProject().getId().equals(projectId)) {
            throw new BusinessRuleException("La asignación no corresponde al proyecto indicado.");
        }

        projectAssignmentRepository.delete(assignment);
    }

    @Transactional(readOnly = true)
    public ProjectResourceRequirementsResponseDTO getResourceRequirements(UUID projectId, UserPrincipal currentUser) {
        ProjectEntity project = projectRepository.findById(projectId)
                .orElseThrow(() -> new ResourceNotFoundException("Proyecto no encontrado con ID: " + projectId));
        validateTenantAccess(project, currentUser);
        return buildResourceRequirementsDTO(project);
    }

    /** Valida estrictamente que se haya cubierto todo el personal y maquinaria presupuestados antes de iniciar ejecución. */
    public void validateProjectReadyToStart(ProjectEntity project) {
        ProjectResourceRequirementsResponseDTO summary = buildResourceRequirementsDTO(project);
        List<String> missing = new ArrayList<>();
        if (summary.getAssignedEmployees() < summary.getBudgetedEmployees()) {
            int faltanEmp = summary.getBudgetedEmployees() - summary.getAssignedEmployees();
            missing.add("Personal asignado " + summary.getAssignedEmployees() + "/" + summary.getBudgetedEmployees()
                    + " (faltan " + faltanEmp + ")");
        }
        if (summary.getAssignedMachinery() < summary.getBudgetedMachinery()) {
            int faltanMach = summary.getBudgetedMachinery() - summary.getAssignedMachinery();
            missing.add("Maquinaria asignada " + summary.getAssignedMachinery() + "/" + summary.getBudgetedMachinery()
                    + " (faltan " + faltanMach + ")");
        }
        if (!missing.isEmpty()) {
            throw new BusinessRuleException("No se puede iniciar el proyecto sin completar los recursos presupuestados en la cotización: "
                    + String.join("; ", missing) + ".");
        }
    }

    private ProjectResourceRequirementsResponseDTO buildResourceRequirementsDTO(ProjectEntity project) {
        List<QuotationLaborRequirementEntity> laborReqs = loadLaborRequirements(project);
        List<QuotationDetailEntity> equipmentReqs = loadEquipmentRequirements(project);

        int budgetedEmployees = sumBudgetedEmployees(laborReqs);
        int budgetedMachinery = equipmentReqs.size();
        int assignedEmployees = countActiveEmployeeAssignments(project.getId());
        int assignedMachinery = countActiveMachineryAssignments(project.getId());
        boolean readyToStart = assignedEmployees >= budgetedEmployees && assignedMachinery >= budgetedMachinery;

        List<ProjectResourceRequirementsResponseDTO.LaborRequirementSummary> laborSummaries = laborReqs.stream()
                .map(l -> new ProjectResourceRequirementsResponseDTO.LaborRequirementSummary(
                        l.getSpecialtyNeeded(), l.getQuantityRequired(), l.getEstimatedHours()))
                .collect(Collectors.toList());

        List<ProjectResourceRequirementsResponseDTO.EquipmentRequirementSummary> equipmentSummaries = equipmentReqs.stream()
                .map(d -> new ProjectResourceRequirementsResponseDTO.EquipmentRequirementSummary(
                        d.getItemDescription(), d.getQuantity()))
                .collect(Collectors.toList());

        QuotationEntity quotation = project.getQuotation();
        return new ProjectResourceRequirementsResponseDTO(
                project.getId(),
                quotation != null ? quotation.getId() : null,
                quotation != null ? quotation.getQuotationNumber() : null,
                budgetedEmployees,
                assignedEmployees,
                budgetedMachinery,
                assignedMachinery,
                readyToStart,
                laborSummaries,
                equipmentSummaries
        );
    }

    private List<QuotationLaborRequirementEntity> loadLaborRequirements(ProjectEntity project) {
        if (project.getQuotation() == null || quotationLaborRequirementRepository == null) {
            return List.of();
        }
        List<QuotationLaborRequirementEntity> reqs = quotationLaborRequirementRepository.findByQuotationId(project.getQuotation().getId());
        return reqs != null ? reqs : List.of();
    }

    private List<QuotationDetailEntity> loadEquipmentRequirements(ProjectEntity project) {
        if (project.getQuotation() == null || quotationDetailRepository == null) {
            return List.of();
        }
        List<QuotationDetailEntity> details = quotationDetailRepository.findByQuotationId(project.getQuotation().getId());
        if (details == null) {
            return List.of();
        }
        return details.stream()
                .filter(d -> d.getItemType() != null && "EQUIPO".equalsIgnoreCase(d.getItemType().trim()))
                .collect(Collectors.toList());
    }

    private int sumBudgetedEmployees(List<QuotationLaborRequirementEntity> laborReqs) {
        return laborReqs.stream()
                .mapToInt(l -> l.getQuantityRequired() != null ? Math.max(0, l.getQuantityRequired()) : 0)
                .sum();
    }

    private int countActiveEmployeeAssignments(UUID projectId) {
        if (projectId == null) {
            return 0;
        }
        List<ProjectAssignmentEntity> assignments = projectAssignmentRepository.findByProjectId(projectId);
        if (assignments == null) {
            return 0;
        }
        return (int) assignments.stream().filter(this::isActiveEmployeeAssignment).count();
    }

    private int countActiveMachineryAssignments(UUID projectId) {
        if (projectId == null) {
            return 0;
        }
        List<ProjectMachineryAssignmentEntity> assignments = projectMachineryAssignmentRepository.findByProjectId(projectId);
        if (assignments == null) {
            return 0;
        }
        return (int) assignments.stream().filter(this::isActiveMachineryAssignment).count();
    }

    private boolean isActiveEmployeeAssignment(ProjectAssignmentEntity assignment) {
        return assignment.getIsActive() == null || Boolean.TRUE.equals(assignment.getIsActive());
    }

    private boolean isActiveMachineryAssignment(ProjectMachineryAssignmentEntity assignment) {
        return assignment.getStatus() == null || !"DEVUELTO".equalsIgnoreCase(assignment.getStatus().trim());
    }

    private boolean isInProgressStatus(String status) {
        if (status == null) {
            return false;
        }
        String norm = status.trim().toUpperCase();
        return "EN_PROCESO".equals(norm) || "EN PROGRESO".equals(norm);
    }

    private boolean isCompletedStatus(String status) {
        if (status == null) {
            return false;
        }
        return "COMPLETADO".equals(status.trim().toUpperCase());
    }

    private void validateTenantAccess(ProjectEntity project, UserPrincipal currentUser) {
        if (project.getCompany() == null || currentUser == null) return;
        boolean isSuperAdmin = "ROLE_SUPERADMIN".equals(currentUser.getRole());
        if (!isSuperAdmin) {
            if (currentUser.getCompanyId() == null || !currentUser.getCompanyId().equals(project.getCompany().getId())) {
                throw new AccessDeniedException("Acceso denegado: No tiene permisos para acceder a recursos de otra empresa.");
            }
        }
    }

    private ProjectInventoryConsumptionResponseDTO mapToInventoryConsumptionDTO(ProjectInventoryConsumptionEntity saved) {
        InventoryItemEntity item = saved.getInventoryItem();
        return new ProjectInventoryConsumptionResponseDTO(
                saved.getId(),
                saved.getProject() != null ? saved.getProject().getId() : null,
                item != null ? item.getId() : null,
                item != null ? item.getSku() : null,
                item != null ? item.getName() : null,
                saved.getQuantityConsumed(),
                item != null ? item.getStockQuantity() : 0,
                saved.getConsumptionDate()
        );
    }

    private ProjectMachineryAssignmentResponseDTO mapToMachineryAssignmentDTO(ProjectMachineryAssignmentEntity saved) {
        MachineryEquipmentEntity machinery = saved.getMachineryEquipment();
        return new ProjectMachineryAssignmentResponseDTO(
                saved.getId(),
                saved.getProject() != null ? saved.getProject().getId() : null,
                machinery != null ? machinery.getId() : null,
                machinery != null ? machinery.getCode() : null,
                machinery != null ? machinery.getName() : null,
                saved.getAssignedDate(),
                saved.getReturnDate(),
                saved.getStatus()
        );
    }

    private ProjectAssignmentResponseDTO mapToAssignmentDTO(ProjectAssignmentEntity saved) {
        EmployeeEntity employee = saved.getEmployee();
        return new ProjectAssignmentResponseDTO(
                saved.getId(),
                saved.getProject() != null ? saved.getProject().getId() : null,
                employee != null ? employee.getId() : null,
                employee != null ? employee.getFullName() : null,
                employee != null ? employee.getSpecialty() : null,
                saved.getAssignedRole(),
                saved.getAssignedDate(),
                saved.getIsActive()
        );
    }
}
