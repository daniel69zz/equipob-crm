package com.maxiconecta.crm.gateway.usuario;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public final class UsuarioDtos {

    private UsuarioDtos() {
    }

    public record UsuarioResponse(Long id, String nombreUsuario, String nombreCompleto, String rol, boolean activo,
                                  String correo) {

        public static UsuarioResponse de(Usuario usuario) {
            return new UsuarioResponse(usuario.getId(), usuario.getNombreUsuario(), usuario.getNombreCompleto(),
                    usuario.getRol().getCodigo(), usuario.isActivo(), usuario.getCorreo());
        }
    }

    public record CrearUsuarioRequest(
            @NotBlank @Pattern(regexp = "[a-z0-9._-]{3,60}", message = "solo minúsculas, números, punto, guion y guion bajo (3 a 60)")
            String nombreUsuario,
            @NotBlank String nombreCompleto,
            @NotBlank @Size(min = 8, message = "debe tener al menos 8 caracteres") String password,
            @NotBlank String rol,
            // SCRUM-701: opcional; los gerentes con correo reciben las alertas de KPIs (SCRUM-666).
            @Email @Size(max = 150) String correo) {

        public CrearUsuarioRequest(String nombreUsuario, String nombreCompleto, String password, String rol) {
            this(nombreUsuario, nombreCompleto, password, rol, null);
        }
    }

    /** SCRUM-701: cambia o quita el correo de un usuario. */
    public record CambiarCorreoRequest(@Email @Size(max = 150) String correo) {
    }

    public record AsignarRolRequest(@NotBlank String rol) {
    }
}
