package com.theieltsspells.aimentor.application.access;

import com.theieltsspells.aimentor.infrastructure.access.AiAccessRepository;
import com.theieltsspells.shared.ai.AiProvider;
import com.theieltsspells.shared.application.ConflictException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.*;
import java.util.UUID;
import static com.theieltsspells.aimentor.application.access.AiAccessTypes.*;

@Service
public class AiConnectionsService {
    private final AiAccessRepository repository;
    private final PersonalAiCipher cipher;
    public AiConnectionsService(AiAccessRepository repository,PersonalAiCipher cipher) { this.repository=repository;this.cipher=cipher; }
    @Transactional(readOnly=true)
    public StudentAccess get(UUID owner) {
        return new StudentAccess(repository.configuration(cipher.available()),repository.providers(),repository.policies(),
                repository.connections(owner),repository.preferences(owner));
    }
    public void requireEligible(UUID owner,AiProvider provider) {
        var config=repository.configuration(cipher.available()); var approval=repository.provider(provider);
        if(!config.enabled() || !approval.enabled() || approval.reviewedAt()==null) throw AiAccessException.denied();
        requireActiveStudent(owner);
    }
    /** AI access requires an active learner account, independently of age or date-of-birth completeness. */
    public void requireActiveStudent(UUID owner) {
        if(!repository.isActiveStudent(owner)) throw AiAccessException.denied();
    }
    public void requireSystemTutorEligible(UUID owner,AiProvider provider) {
        // Preserve the supported-provider registry; age is not an access prerequisite.
        repository.provider(provider);
        requireActiveStudent(owner);
    }
    @Transactional
    public Connection save(UUID owner,AiProvider provider,SaveConnection input) {
        requireEligible(owner,provider); repository.lockOwner(owner);
        var old=repository.connections(owner).stream().filter(c->c.provider().equals(provider)).findFirst();
        if(old.map(Connection::revision).orElse(0L)!=input.revision()) throw new ConflictException("Kết nối đã thay đổi. Vui lòng tải lại.");
        UUID id=old.map(Connection::id).orElseGet(UUID::randomUUID);
        String key=input.apiKey().trim();
        if(key.length()<8 || key.chars().anyMatch(Character::isWhitespace)) throw AiAccessException.denied();
        var encrypted=cipher.encrypt(owner,id,provider.name(),key);
        repository.update("""
                insert into ai_personal_connections(id,owner_id,provider,ciphertext,encryption_key_id,masked_key,revision)
                values (?,?,?,?,?,?,1) on conflict(owner_id,provider) do update set ciphertext=excluded.ciphertext,
                encryption_key_id=excluded.encryption_key_id,masked_key=excluded.masked_key,enabled=true,state='UNTESTED',
                checked_at=null,last_error=null,revision=ai_personal_connections.revision+1,credential_version=ai_personal_connections.credential_version+1
                """,id,owner,provider.name(),encrypted,cipher.activeKeyId(),"••••"+key.substring(key.length()-4));
        revokePreferences(owner,provider);
        repository.audit(owner,"REPLACE_CONNECTION",id.toString());return repository.stored(owner,id).metadata();
    }
    @Transactional
    public Connection toggle(UUID owner,UUID id,ToggleConnection input) {
        repository.lockOwner(owner);var stored=repository.stored(owner,id);
        if(stored.metadata().revision()!=input.revision()) throw new ConflictException("Kết nối đã thay đổi. Vui lòng tải lại.");
        repository.update("update ai_personal_connections set enabled=?,state=?,revision=revision+1,credential_version=credential_version+1 where id=? and owner_id=?",
                input.enabled(),input.enabled()?"UNTESTED":"DISABLED",id,owner);
        if(!input.enabled()) revokePreferences(owner,stored.provider());
        repository.audit(owner,input.enabled()?"ENABLE_CONNECTION":"DISABLE_CONNECTION",id.toString());return repository.stored(owner,id).metadata();
    }
    @Transactional
    public void delete(UUID owner,UUID id) {
        repository.lockOwner(owner);var stored=repository.stored(owner,id);
        revokePreferences(owner,stored.provider());
        repository.update("delete from ai_personal_connections where id=? and owner_id=?",id,owner);
        repository.audit(owner,"DELETE_CONNECTION",id.toString());
    }
    @Transactional
    public Connection rotate(UUID owner,UUID id) {
        repository.lockOwner(owner);var stored=repository.stored(owner,id);
        var clear=cipher.decrypt(owner,id,stored.provider().name(),stored.keyId(),stored.ciphertext());
        repository.update("update ai_personal_connections set ciphertext=?,encryption_key_id=?,revision=revision+1,credential_version=credential_version+1 where id=? and owner_id=?",
                cipher.encrypt(owner,id,stored.provider().name(),clear),cipher.activeKeyId(),id,owner);
        repository.audit(owner,"ROTATE_ENCRYPTION",id.toString());return repository.stored(owner,id).metadata();
    }
    @Transactional
    public Preference preference(UUID owner,PreferenceUpdate input) {
        repository.lockOwner(owner);
        var policy=repository.policy(input.feature());
        if(input.feature().official() || input.feature()==Feature.CONNECTION_TEST) throw AiAccessException.denied();
        if(input.source()==Source.SYSTEM && policy.policy()==Policy.PERSONAL_ONLY) throw AiAccessException.denied();
        if(input.source()==Source.SYSTEM)repository.update("delete from ai_learning_data_consents where owner_id=? and feature=?",owner,input.feature().name());
        if(input.source()==Source.PERSONAL) {
            if(policy.policy()==Policy.SYSTEM_ONLY || !policy.enabled() || input.provider()==null || !CONSENT_VERSION.equals(input.consentVersion())) throw AiAccessException.denied();
            requireEligible(owner,input.provider());
            var connection=repository.connections(owner).stream().filter(c->c.provider().equals(input.provider())&&c.enabled()).findFirst().orElseThrow(AiAccessException::denied);
            repository.stored(owner,connection.id());
        }
        repository.update("""
                insert into ai_user_preferences(owner_id,feature,source,provider,consent_version,consent_at) values (?,?,?,?,?,?)
                on conflict(owner_id,feature) do update set source=excluded.source,provider=excluded.provider,
                consent_version=excluded.consent_version,consent_at=excluded.consent_at
                """,owner,input.feature().name(),input.source().name(),input.source()==Source.PERSONAL?input.provider().name():null,
                input.source()==Source.PERSONAL?CONSENT_VERSION:null,input.source()==Source.PERSONAL?Instant.now().atOffset(ZoneOffset.UTC):null);
        repository.audit(owner,"UPDATE_PREFERENCE",input.feature().name());
        return repository.preferences(owner).stream().filter(p->p.feature()==input.feature()).findFirst().orElseThrow();
    }
    private void revokePreferences(UUID owner,AiProvider provider) {
        repository.update("delete from ai_user_preferences where owner_id=? and provider=?",owner,provider.name());
    }
}
