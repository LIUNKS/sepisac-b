package com.sepisac.backend.service;

import com.sepisac.backend.dto.InvoiceFilterDTO;
import com.sepisac.backend.dto.InvoicePaymentCreateDTO;
import com.sepisac.backend.dto.InvoicePaymentResponseDTO;
import com.sepisac.backend.dto.InvoiceResponseDTO;
import com.sepisac.backend.dto.PageResponseDTO;
import com.sepisac.backend.exception.BusinessRuleException;
import com.sepisac.backend.exception.OverpaymentException;
import com.sepisac.backend.exception.ResourceNotFoundException;
import com.sepisac.backend.model.*;
import com.sepisac.backend.repository.*;
import com.sepisac.backend.security.UserPrincipal;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class InvoiceService {

    private static final Logger log = LoggerFactory.getLogger(InvoiceService.class);

    private final InvoiceRepository invoiceRepository;
    private final InvoicePaymentRepository invoicePaymentRepository;
    private final QuotationRepository quotationRepository;
    private final ProjectRepository projectRepository;
    private final AuditLogService auditLogService;

    @Autowired
    public InvoiceService(
            InvoiceRepository invoiceRepository,
            InvoicePaymentRepository invoicePaymentRepository,
            QuotationRepository quotationRepository,
            ProjectRepository projectRepository,
            AuditLogService auditLogService) {
        this.invoiceRepository = invoiceRepository;
        this.invoicePaymentRepository = invoicePaymentRepository;
        this.quotationRepository = quotationRepository;
        this.projectRepository = projectRepository;
        this.auditLogService = auditLogService;
    }

    @Transactional(rollbackFor = Exception.class)
    public InvoiceResponseDTO createInvoiceFromQuotation(UUID quotationId, UserPrincipal currentUser) {
        QuotationEntity quotation = quotationRepository.findById(quotationId)
                .orElseThrow(() -> new ResourceNotFoundException("Cotización no encontrada con ID: " + quotationId));

        if (!"APROBADA".equalsIgnoreCase(quotation.getStatus())) {
            throw new BusinessRuleException("Solo se pueden emitir facturas para cotizaciones aprobadas. Estado actual: " + quotation.getStatus());
        }

        enforceTenantAccess(quotation.getCompany().getId(), currentUser);

        String invoiceNumber = "FAC-" + quotation.getQuotationNumber();
        if (invoiceRepository.existsByCompanyIdAndInvoiceNumber(quotation.getCompany().getId(), invoiceNumber)) {
            invoiceNumber = invoiceNumber + "-" + UUID.randomUUID().toString().substring(0, 5).toUpperCase();
        }

        // Buscar si ya existe un proyecto asociado a esta cotización
        ProjectEntity associatedProject = projectRepository.findByCompanyId(quotation.getCompany().getId()).stream()
                .filter(p -> p.getQuotation() != null && quotationId.equals(p.getQuotation().getId()))
                .findFirst()
                .orElse(null);

        InvoiceEntity invoice = new InvoiceEntity();
        invoice.setCompany(quotation.getCompany());
        invoice.setQuotation(quotation);
        invoice.setProject(associatedProject);
        invoice.setInvoiceNumber(invoiceNumber);
        invoice.setCurrency(quotation.getCurrency() != null ? quotation.getCurrency() : "PEN");
        invoice.setTotalAmount(quotation.getTotalAmount() != null ? quotation.getTotalAmount() : BigDecimal.ZERO);
        invoice.setPaymentStatus("PENDIENTE");
        invoice.setIssueDate(LocalDate.now());
        invoice.setDueDate(LocalDate.now().plusDays(30));
        invoice.setIsDeleted(false);

        InvoiceEntity savedInvoice = invoiceRepository.save(invoice);

        if (currentUser != null) {
            auditLogService.log(
                    savedInvoice.getCompany().getId(),
                    currentUser.getId(),
                    "INVOICE_CREATED",
                    "FINANCE",
                    "Factura emitida exitosamente: " + savedInvoice.getInvoiceNumber() + " por monto " + savedInvoice.getTotalAmount()
            );
        }

        return mapToInvoiceDTO(savedInvoice, BigDecimal.ZERO);
    }

    @Transactional(rollbackFor = Exception.class)
    public Optional<InvoiceResponseDTO> createInvoiceForCompletedProject(ProjectEntity project) {
        if (project == null || project.getCompany() == null || project.getQuotation() == null) {
            log.warn("No se pudo generar factura automática: proyecto, empresa o cotización nulos.");
            return Optional.empty();
        }

        QuotationEntity quotation = project.getQuotation();
        if (!"APROBADA".equalsIgnoreCase(quotation.getStatus())) {
            log.warn("Omitiendo facturación automática para proyecto {}: la cotización {} no está APROBADA (estado actual: {}).",
                    project.getCode(), quotation.getQuotationNumber(), quotation.getStatus());
            return Optional.empty();
        }

        if (project.getId() != null) {
            List<InvoiceEntity> projectInvoices = invoiceRepository.findByProjectId(project.getId());
            if (projectInvoices != null && projectInvoices.stream()
                    .anyMatch(inv -> inv != null && !"ANULADA".equalsIgnoreCase(inv.getPaymentStatus()))) {
                return Optional.empty();
            }
        }

        List<InvoiceEntity> quotationInvoices = invoiceRepository.findByQuotationId(quotation.getId());
        if (quotationInvoices != null) {
            Optional<InvoiceEntity> activeQuotationInvoice = quotationInvoices.stream()
                    .filter(inv -> inv != null && !"ANULADA".equalsIgnoreCase(inv.getPaymentStatus()))
                    .findFirst();
            if (activeQuotationInvoice.isPresent()) {
                InvoiceEntity existing = activeQuotationInvoice.get();
                if (existing.getProject() == null) {
                    existing.setProject(project);
                    invoiceRepository.save(existing);
                }
                return Optional.empty();
            }
        }

        String suffixBase = (quotation.getQuotationNumber() != null && !quotation.getQuotationNumber().isBlank())
                ? quotation.getQuotationNumber()
                : project.getCode();
        String invoiceNumber = "FAC-" + suffixBase;
        if (invoiceRepository.existsByCompanyIdAndInvoiceNumber(project.getCompany().getId(), invoiceNumber)) {
            invoiceNumber = invoiceNumber + "-" + UUID.randomUUID().toString().substring(0, 5).toUpperCase();
        }

        InvoiceEntity invoice = new InvoiceEntity();
        invoice.setCompany(project.getCompany());
        invoice.setQuotation(quotation);
        invoice.setProject(project);
        invoice.setInvoiceNumber(invoiceNumber);
        invoice.setCurrency(quotation.getCurrency() != null ? quotation.getCurrency() : "PEN");
        invoice.setTotalAmount(quotation.getTotalAmount() != null ? quotation.getTotalAmount() : BigDecimal.ZERO);
        invoice.setPaymentStatus("PENDIENTE");
        invoice.setIssueDate(LocalDate.now());
        invoice.setDueDate(LocalDate.now().plusDays(30));
        invoice.setIsDeleted(false);

        InvoiceEntity savedInvoice = invoiceRepository.save(invoice);

        if (auditLogService != null) {
            UserPrincipal currentUser = resolveCurrentUser();
            UUID actorId = currentUser != null ? currentUser.getId() : null;
            auditLogService.log(
                    savedInvoice.getCompany().getId(),
                    actorId,
                    "INVOICE_CREATED",
                    "FINANCE",
                    "Factura generada automáticamente al completar proyecto " + project.getCode() + ": "
                            + savedInvoice.getInvoiceNumber() + " por monto " + savedInvoice.getTotalAmount()
            );
        }

        return Optional.of(mapToInvoiceDTO(savedInvoice, BigDecimal.ZERO));
    }

    private UserPrincipal resolveCurrentUser() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof UserPrincipal userPrincipal) {
            return userPrincipal;
        }
        return null;
    }

    @Transactional(readOnly = true)
    public InvoiceResponseDTO getInvoiceById(UUID id, UserPrincipal currentUser) {
        InvoiceEntity invoice = invoiceRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Factura no encontrada con ID: " + id));

        enforceTenantAccess(invoice.getCompany().getId(), currentUser);

        BigDecimal totalPaid = invoicePaymentRepository.sumAmountPaidByInvoiceId(id);
        return mapToInvoiceDTO(invoice, totalPaid != null ? totalPaid : BigDecimal.ZERO);
    }

    @Transactional(readOnly = true)
    public List<InvoiceResponseDTO> getInvoicesByStatus(String status, UUID companyId, UserPrincipal currentUser) {
        UUID effectiveCompanyId = resolveCompanyId(companyId, currentUser);

        String normalizedStatus = status != null ? status.trim().toUpperCase() : "PENDIENTE";

        List<InvoiceEntity> invoices;
        if (effectiveCompanyId != null) {
            invoices = invoiceRepository.findByCompanyIdAndPaymentStatus(effectiveCompanyId, normalizedStatus);
        } else {
            invoices = invoiceRepository.findByPaymentStatus(normalizedStatus);
        }

        return mapInvoicesToDTOs(invoices);
    }

    @Transactional(rollbackFor = Exception.class)
    public InvoicePaymentResponseDTO registerPayment(UUID invoiceId, InvoicePaymentCreateDTO dto, UserPrincipal currentUser) {
        InvoiceEntity invoice = invoiceRepository.findById(invoiceId)
                .orElseThrow(() -> new ResourceNotFoundException("Factura no encontrada con ID: " + invoiceId));

        enforceTenantAccess(invoice.getCompany().getId(), currentUser);

        // Validación de moneda (Test 3: Integridad de divisas)
        BigDecimal effectiveAmount = dto.getAmountPaid();
        if (dto.getCurrency() != null && !dto.getCurrency().trim().isEmpty()) {
            String paymentCurrency = dto.getCurrency().trim().toUpperCase();
            String invoiceCurrency = invoice.getCurrency() != null ? invoice.getCurrency().toUpperCase() : "PEN";

            if (!paymentCurrency.equals(invoiceCurrency)) {
                if (dto.getExchangeRate() == null || dto.getExchangeRate().compareTo(BigDecimal.ZERO) <= 0) {
                    throw new IllegalArgumentException("Incompatibilidad de divisas: la factura está emitida en " + 
                            invoiceCurrency + " y el pago se envió en " + paymentCurrency + " sin una tasa de conversión válida.");
                }
                // Si la factura está en PEN y el pago en USD, convertir aplicando exchangeRate: USD * Tasa = PEN
                if ("USD".equals(paymentCurrency) && "PEN".equals(invoiceCurrency)) {
                    effectiveAmount = dto.getAmountPaid().multiply(dto.getExchangeRate()).setScale(2, RoundingMode.HALF_UP);
                } else if ("PEN".equals(paymentCurrency) && "USD".equals(invoiceCurrency)) {
                    effectiveAmount = dto.getAmountPaid().divide(dto.getExchangeRate(), 2, RoundingMode.HALF_UP);
                }
            }
        }

        // Consultar sumatoria actual a nivel de base de datos (Criterio 4.3)
        BigDecimal totalPaidBefore = invoicePaymentRepository.sumAmountPaidByInvoiceId(invoiceId);
        if (totalPaidBefore == null) {
            totalPaidBefore = BigDecimal.ZERO;
        }

        // Precisión financiera con BigDecimal (Criterio 4.1)
        BigDecimal balanceDue = invoice.getTotalAmount().subtract(totalPaidBefore);

        // Prevención de sobrepagos (Test 2: HTTP 422)
        if (effectiveAmount.compareTo(balanceDue) > 0) {
            throw new OverpaymentException("El abono de " + effectiveAmount + " " + invoice.getCurrency() + 
                    " excede el saldo deudor pendiente de " + balanceDue + " " + invoice.getCurrency() + 
                    " para la factura " + invoice.getInvoiceNumber());
        }

        // Registrar el pago en invoice_payments
        InvoicePaymentEntity payment = new InvoicePaymentEntity();
        payment.setInvoice(invoice);
        payment.setAmountPaid(effectiveAmount);
        payment.setPaymentMethod(dto.getPaymentMethod().toUpperCase());
        payment.setReferenceCode(dto.getReferenceCode());
        payment.setPaymentDate(dto.getPaymentDate() != null ? dto.getPaymentDate() : OffsetDateTime.now());

        InvoicePaymentEntity savedPayment = invoicePaymentRepository.save(payment);

        // Actualizar automáticamente el estado de la factura (Test 1)
        BigDecimal totalPaidAfter = totalPaidBefore.add(effectiveAmount);
        BigDecimal newBalance = invoice.getTotalAmount().subtract(totalPaidAfter);

        String resultingStatus;
        if (newBalance.compareTo(BigDecimal.ZERO) <= 0) {
            resultingStatus = "PAGADA";
        } else {
            resultingStatus = "PARCIAL";
        }

        invoice.setPaymentStatus(resultingStatus);
        invoiceRepository.save(invoice);

        // Auditoría RLS (Sección 1.3)
        if (currentUser != null) {
            auditLogService.log(
                    invoice.getCompany().getId(),
                    currentUser.getId(),
                    "PAYMENT_RECEIVED",
                    "FINANCE",
                    "Abono de " + effectiveAmount + " " + invoice.getCurrency() + " registrado para factura " + 
                            invoice.getInvoiceNumber() + ". Estado resultante: " + resultingStatus
            );
        }

        return new InvoicePaymentResponseDTO(
                savedPayment.getId(),
                invoice.getId(),
                invoice.getInvoiceNumber(),
                savedPayment.getAmountPaid(),
                savedPayment.getPaymentMethod(),
                savedPayment.getReferenceCode(),
                savedPayment.getPaymentDate(),
                resultingStatus,
                newBalance.max(BigDecimal.ZERO)
        );
    }

    @Transactional(readOnly = true)
    public List<InvoicePaymentResponseDTO> getPaymentsByInvoice(UUID invoiceId, UserPrincipal currentUser) {
        InvoiceEntity invoice = invoiceRepository.findById(invoiceId)
                .orElseThrow(() -> new ResourceNotFoundException("Factura no encontrada con ID: " + invoiceId));

        enforceTenantAccess(invoice.getCompany().getId(), currentUser);

        return invoicePaymentRepository.findByInvoiceId(invoiceId).stream()
                .map(p -> new InvoicePaymentResponseDTO(
                        p.getId(),
                        invoice.getId(),
                        invoice.getInvoiceNumber(),
                        p.getAmountPaid(),
                        p.getPaymentMethod(),
                        p.getReferenceCode(),
                        p.getPaymentDate(),
                        invoice.getPaymentStatus(),
                        BigDecimal.ZERO
                ))
                .collect(Collectors.toList());
    }

    private void enforceTenantAccess(UUID resourceCompanyId, UserPrincipal currentUser) {
        if (currentUser == null) return;
        boolean isSuperAdmin = currentUser.getAuthorities().stream()
                .anyMatch(a -> "ROLE_SUPERADMIN".equals(a.getAuthority()));
        if (!isSuperAdmin && !resourceCompanyId.equals(currentUser.getCompanyId())) {
            throw new ResourceNotFoundException("Factura no encontrada");
        }
    }

    private UUID resolveCompanyId(UUID companyIdParam, UserPrincipal currentUser) {
        if (currentUser == null) return companyIdParam;
        boolean isSuperAdmin = currentUser.getAuthorities().stream()
                .anyMatch(a -> "ROLE_SUPERADMIN".equals(a.getAuthority()));
        if (isSuperAdmin) {
            return companyIdParam;
        }
        return currentUser.getCompanyId();
    }

    private InvoiceResponseDTO mapToInvoiceDTO(InvoiceEntity invoice, BigDecimal totalPaid) {
        BigDecimal totalAmount = invoice.getTotalAmount() != null ? invoice.getTotalAmount() : BigDecimal.ZERO;
        BigDecimal paid = totalPaid != null ? totalPaid : BigDecimal.ZERO;
        BigDecimal balance = totalAmount.subtract(paid).max(BigDecimal.ZERO);

        return new InvoiceResponseDTO(
                invoice.getId(),
                invoice.getCompany().getId(),
                invoice.getCompany().getBusinessName(),
                invoice.getQuotation() != null ? invoice.getQuotation().getId() : null,
                invoice.getQuotation() != null ? invoice.getQuotation().getQuotationNumber() : null,
                invoice.getProject() != null ? invoice.getProject().getId() : null,
                invoice.getProject() != null ? invoice.getProject().getCode() : null,
                invoice.getQuotation() != null ? invoice.getQuotation().getClientName() : null,
                invoice.getInvoiceNumber(),
                invoice.getCurrency(),
                totalAmount,
                paid,
                balance,
                invoice.getPaymentStatus(),
                invoice.getIssueDate(),
                invoice.getDueDate(),
                invoice.getCreatedAt()
        );
    }

    private List<InvoiceResponseDTO> mapInvoicesToDTOs(List<InvoiceEntity> invoices) {
        if (invoices == null || invoices.isEmpty()) {
            return Collections.emptyList();
        }

        List<UUID> invoiceIds = invoices.stream().map(InvoiceEntity::getId).toList();
        Map<UUID, BigDecimal> paidMap = new HashMap<>();
        List<Object[]> paidRows = invoicePaymentRepository.sumAmountPaidByInvoiceIds(invoiceIds);
        for (Object[] row : paidRows) {
            UUID invId = (UUID) row[0];
            BigDecimal sum = (BigDecimal) row[1];
            paidMap.put(invId, sum != null ? sum : BigDecimal.ZERO);
        }

        return invoices.stream()
                .map(inv -> mapToInvoiceDTO(inv, paidMap.getOrDefault(inv.getId(), BigDecimal.ZERO)))
                .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public PageResponseDTO<InvoiceResponseDTO> getInvoicesPaged(InvoiceFilterDTO filter, UserPrincipal currentUser) {
        UUID effectiveCompanyId = resolveCompanyId(filter != null ? filter.getCompanyId() : null, currentUser);

        int page = (filter != null && filter.getPage() >= 0) ? filter.getPage() : 0;
        int size = (filter != null && filter.getSize() > 0) ? filter.getSize() : 10;
        String sortStr = (filter != null && filter.getSort() != null) ? filter.getSort() : "createdAt,desc";

        Sort.Direction direction = Sort.Direction.DESC;
        String property = "createdAt";
        if (sortStr != null && !sortStr.trim().isEmpty()) {
            String[] parts = sortStr.split(",");
            property = parts[0].trim();
            if (parts.length > 1 && "asc".equalsIgnoreCase(parts[1].trim())) {
                direction = Sort.Direction.ASC;
            }
        }
        Pageable pageable = PageRequest.of(page, size, Sort.by(direction, property));

        String status = (filter != null && filter.getStatus() != null && !filter.getStatus().trim().isEmpty()) 
                ? filter.getStatus().trim().toUpperCase() : null;
        String search = (filter != null && filter.getSearch() != null && !filter.getSearch().trim().isEmpty())
                ? "%" + filter.getSearch().trim().toLowerCase() + "%" : null;

        Page<InvoiceEntity> pageResult;
        if (effectiveCompanyId != null) {
            pageResult = invoiceRepository.findByCompanyIdWithFilters(effectiveCompanyId, status, search, pageable);
        } else {
            pageResult = invoiceRepository.findAllWithFiltersGlobal(status, search, pageable);
        }

        List<InvoiceResponseDTO> content = mapInvoicesToDTOs(pageResult.getContent());

        return new PageResponseDTO<>(
                content,
                pageResult.getNumber(),
                pageResult.getSize(),
                pageResult.getTotalElements(),
                pageResult.getTotalPages(),
                pageResult.isFirst(),
                pageResult.isLast()
        );
    }

    @Transactional(rollbackFor = Exception.class)
    public InvoiceResponseDTO cancelInvoice(UUID invoiceId, String reason, UserPrincipal currentUser) {
        InvoiceEntity invoice = invoiceRepository.findById(invoiceId)
                .orElseThrow(() -> new ResourceNotFoundException("Factura no encontrada con ID: " + invoiceId));

        enforceTenantAccess(invoice.getCompany().getId(), currentUser);

        if ("ANULADA".equalsIgnoreCase(invoice.getPaymentStatus())) {
            throw new BusinessRuleException("La factura ya se encuentra anulada.");
        }

        BigDecimal totalPaid = invoicePaymentRepository.sumAmountPaidByInvoiceId(invoiceId);
        if (totalPaid != null && totalPaid.compareTo(BigDecimal.ZERO) > 0) {
            throw new BusinessRuleException("No se puede anular una factura con pagos registrados. Debe reversar o anular los abonos primero.");
        }

        invoice.setPaymentStatus("ANULADA");
        InvoiceEntity updated = invoiceRepository.save(invoice);

        if (currentUser != null) {
            auditLogService.log(
                    updated.getCompany().getId(),
                    currentUser.getId(),
                    "INVOICE_CANCELLED",
                    "FINANCE",
                    "Factura anulada: " + updated.getInvoiceNumber() + ". Motivo: " + (reason != null ? reason : "Sin motivo especificado")
            );
        }

        return mapToInvoiceDTO(updated, BigDecimal.ZERO);
    }
}
