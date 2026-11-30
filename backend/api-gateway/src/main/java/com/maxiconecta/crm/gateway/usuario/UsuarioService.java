package com.maxiconecta.crm.gateway.usuario;

import com.maxiconecta.crm.gateway.auditoria.AuditoriaService;
import com.maxiconecta.crm.gateway.comun.ConflictoException;
import com.maxiconecta.crm.gateway.comun.RecursoNoEncontradoException;
import com.maxiconecta.crm.gateway.comun.ReglaNegocioException;
import com.maxiconecta.crm.gateway.rol.Rol;
import com.maxiconecta.crm.gateway.rol.RolService;
import com.maxiconecta.crm.gateway.seguridad.SesionToken;
import com.maxiconecta.crm.gateway.usuario.UsuarioDtos.CrearUsuarioRequest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

@Service
public class UsuarioService {

    private final UsuarioRepository usuarioRepository;
    private final RolService rolService;
    private final PasswordEncoder passwordEncoder;
    private final AuditoriaService auditoriaService;

    public UsuarioService(UsuarioRepository usuarioRepository, RolService rolService, PasswordEncoder passwordEncoder,
                          AuditoriaService auditoriaService) {
        this.usuarioRepository = usuarioRepository;
        this.rolService = rolService;
        this.passwordEncoder = passwordEncoder;
        this.auditoriaService = auditoriaService;
    }

    /**
     * Devuelve el usuario si la contraseña es correcta y tanto el usuario como su rol están activos.
     */
    @Transactional(readOnly = true)
    public Optional<Usuario> autenticar(String nombreUsuario, String password) {
        return usuarioRepository.findByNombreUsuario(nombreUsuario)
                .filter(Usuario::isActivo)
                .filter(usuario -> usuario.getRol().isActivo())
                .filter(usuario -> passwordEncoder.matches(password, usuario.getPasswordHash()));
    }

    /**
     * Rol y permisos vigentes del usuario según la base de datos. Vacío si el usuario
     * no existe, está desactivado o su rol está desactivado. El Gateway lo consulta en cada
     * petición para que un cambio de rol o una desactivación rijan de inmediato.
     */
    @Transactional(readOnly = true)
    public Optional<SesionToken> sesionVigente(String nombreUsuario) {
        return usuarioRepository.findByNombreUsuario(nombreUsuario)
                .filter(Usuario::isActivo)
                .filter(usuario -> usuario.getRol().isActivo())
                .map(usuario -> new SesionToken(usuario.getNombreUsuario(), usuario.getNombreCompleto(),
                        usuario.getRol().getCodigo(), usuario.getRol().codigosDePermisos()));
    }

    @Transactional(readOnly = true)
    public List<Usuario> listar() {
        return usuarioRepository.findAll();
    }

    @Transactional
    public Usuario crear(CrearUsuarioRequest solicitud, String actor) {
        if (usuarioRepository.existsByNombreUsuario(solicitud.nombreUsuario())) {
            throw new ConflictoException("Ya existe el usuario " + solicitud.nombreUsuario());
        }
        Rol rol = rolService.buscarActivoPorCodigo(solicitud.rol());
        Usuario usuario = new Usuario(solicitud.nombreUsuario(), solicitud.nombreCompleto(),
                passwordEncoder.encode(solicitud.password()), rol);
        usuario.cambiarCorreo(solicitud.correo());
        Usuario guardado = usuarioRepository.save(usuario);
        auditoriaService.registrar(actor, AuditoriaService.USUARIO_CREADO, "USUARIO", guardado.getId(),
                "usuario=" + guardado.getNombreUsuario() + "; rol=" + rol.getCodigo());
        return guardado;
    }

    /** SCRUM-701: el correo al que llegan las alertas de KPIs; vacío lo quita. */
    @Transactional
    public Usuario cambiarCorreo(Long id, String correo, String actor) {
        Usuario usuario = buscar(id);
        usuario.cambiarCorreo(correo);
        auditoriaService.registrar(actor, AuditoriaService.USUARIO_CORREO_CAMBIADO, "USUARIO", usuario.getId(),
                "usuario=" + usuario.getNombreUsuario() + "; correo=" + (usuario.getCorreo() == null ? "sin correo" : "configurado"));
        return usuario;
    }

    @Transactional
    public Usuario asignarRol(Long id, String codigoRol, String actor) {
        Usuario usuario = buscar(id);
        String rolAnterior = usuario.getRol().getCodigo();
        if (rolAnterior.equals(codigoRol)) {
            return usuario;
        }
        usuario.asignarRol(rolService.buscarActivoPorCodigo(codigoRol));
        auditoriaService.registrar(actor, AuditoriaService.ROL_ASIGNADO, "USUARIO", usuario.getId(),
                "usuario=" + usuario.getNombreUsuario() + "; rol anterior=" + rolAnterior + "; rol nuevo=" + codigoRol);
        return usuario;
    }

    @Transactional
    public Usuario desactivar(Long id, String actor) {
        Usuario usuario = buscar(id);
        if (usuario.getNombreUsuario().equals(actor)) {
            throw new ReglaNegocioException("Un usuario no puede desactivarse a sí mismo");
        }
        usuario.desactivar();
        auditoriaService.registrar(actor, AuditoriaService.USUARIO_DESACTIVADO, "USUARIO", usuario.getId(),
                "usuario=" + usuario.getNombreUsuario());
        return usuario;
    }

    @Transactional
    public void crearAdministradorInicialSiNoHayUsuarios(String nombreUsuario, String nombreCompleto, String password) {
        if (usuarioRepository.count() > 0) {
            return;
        }
        Rol administrador = rolService.buscarActivoPorCodigo("ADMINISTRADOR_CRM");
        Usuario guardado = usuarioRepository.save(
                new Usuario(nombreUsuario, nombreCompleto, passwordEncoder.encode(password), administrador));
        auditoriaService.registrar("sistema", AuditoriaService.USUARIO_CREADO, "USUARIO", guardado.getId(),
                "usuario=" + nombreUsuario + "; rol=ADMINISTRADOR_CRM; administrador inicial");
    }

    private Usuario buscar(Long id) {
        return usuarioRepository.findById(id)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe el usuario con id " + id));
    }
}
