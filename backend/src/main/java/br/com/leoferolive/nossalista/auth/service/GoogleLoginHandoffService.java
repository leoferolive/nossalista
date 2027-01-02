package br.com.leoferolive.nossalista.auth.service;

import br.com.leoferolive.nossalista.user.domain.User;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Resolve a identidade Google e emite o code de handoff numa única transação.
 *
 * <p>A transação termina aqui, e não no handler HTTP, para que uma recusa desfaça tudo e chegue
 * ao chamador como {@link GoogleIdentityRejectedException}. Capturá-la dentro da transação faria
 * o commit lançar {@code UnexpectedRollbackException} e o usuário receberia 500.</p>
 */
@Service
public class GoogleLoginHandoffService {

    private final GoogleIdentityService googleIdentityService;
    private final OAuthCodeStore oauthCodeStore;

    public GoogleLoginHandoffService(GoogleIdentityService googleIdentityService,
                                     OAuthCodeStore oauthCodeStore) {
        this.googleIdentityService = googleIdentityService;
        this.oauthCodeStore = oauthCodeStore;
    }

    /**
     * Vincula ou cria a conta e emite o code; se qualquer etapa falhar, nada é gravado.
     *
     * <pre>{@code
     * String code = handoffService.issueFor(claims);
     * }</pre>
     *
     * @param claims claims do Google recebidas no callback
     * @return code opaco de uso único para o redirect do navegador
     * @throws GoogleIdentityRejectedException se a identidade não puder ser aceita
     */
    @Transactional
    public String issueFor(GoogleIdentityClaims claims) {
        User user = googleIdentityService.resolve(claims);
        return oauthCodeStore.issue(user);
    }
}
