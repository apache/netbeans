/*
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements.  See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership.  The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance
 * with the License.  You may obtain a copy of the License at
 *
 *   http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied.  See the License for the
 * specific language governing permissions and limitations
 * under the License.
 */


package org.netbeans.modules.j2ee.jpa.model;

import com.sun.source.tree.Tree;
import com.sun.source.util.TreePath;
import java.io.IOException;
import java.util.Collection;
import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.AnnotationValue;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.util.ElementFilter;
import javax.lang.model.util.Elements;
import org.netbeans.modules.j2ee.persistence.api.metadata.orm.Attributes;
import org.netbeans.modules.j2ee.persistence.api.metadata.orm.Entity;
import org.netbeans.modules.j2ee.persistence.api.metadata.orm.MappedSuperclass;
import org.netbeans.modules.j2ee.persistence.api.metadata.orm.Table;
import org.netbeans.modules.j2ee.persistence.api.PersistenceScope;
import org.netbeans.modules.j2ee.persistence.dd.PersistenceMetadata;
import org.netbeans.modules.j2ee.persistence.dd.common.Persistence;
import org.openide.filesystems.FileObject;

/**
 * Utility methods for discovering various facts
 * about JPA model
 *
 * @author Sanjeeb.Sahoo@Sun.COM
 * @author Tomasz.Slota@Sun.COM
 */
public class JPAHelper {
    
    private static final Set<String> JAKARTA_ACCESS_TYPE_SINGLETON = Collections.singleton(JPAAnnotations.JAKARTA_ACCESS_TYPE);
    private static final Set<String> JAVAX_ACCESS_TYPE_SINGLETON = Collections.singleton(JPAAnnotations.JAVAX_ACCESS_TYPE);
    private static final Set<String> ID_ANNOTATIONS = Set.of(
            JPAAnnotations.JAKARTA_ID, JPAAnnotations.JAKARTA_EMBEDDED_ID,
            JPAAnnotations.JAVAX_ID, JPAAnnotations.JAVAX_EMBEDDED_ID);

    /**
     * Checks the class and its superclasses for a field or method annotated with
     * {@code @Id} or {@code @EmbeddedId}. It uses javac elements, so it sees the
     * editor content, unlike the metadata model, which only reflects saved files.
     *
     * @param clazz class to inspect
     * @return true if the class or one of its superclasses has an id member
     */
    public static boolean hasIdInJavaHierarchy(TypeElement clazz) {
        TypeElement current = clazz;
        while (current != null) {
            for (Element member : current.getEnclosedElements()) {
                if ((member.getKind() == ElementKind.FIELD || member.getKind() == ElementKind.METHOD)
                        && getFirstAnnotationFromGivenSet(member, ID_ANNOTATIONS) != null) {
                    return true;
                }
            }
            TypeMirror superType = current.getSuperclass();
            current = superType.getKind() == TypeKind.DECLARED
                    ? (TypeElement) ((DeclaredType) superType).asElement() : null;
        }
        return false;
    }

    /**
     * Utility method to find out if any member is annotated as Id or
     * EmbeddedId in this class?
     * It does not check any of the inheritted
     * members.
     *
     * @param javaClass JavaClass whose members will be inspected.
     * @return returns true if atleast one member is annotated as Id or EmbeddedId
     */
    public static boolean isAnyMemberAnnotatedAsIdOrEmbeddedId(Object modelObject) {
        Attributes attrs = null;
        
        if (modelObject instanceof Entity entity){
            attrs = entity.getAttributes();
        } else if (modelObject instanceof MappedSuperclass mappedSuperclass){
            attrs = mappedSuperclass.getAttributes();
        }
        
        if (attrs != null){
            if (attrs.getEmbeddedId() != null){
                return true;
            }
            
            if (attrs.getId().length > 0){
                return true;
            }
        }
        
        return false;
    }
    
    /**
     * @return name of the primary table that will be mapped to given entity class
     */
    public static String getPrimaryTableName(Entity entity){
        Table table = entity.getTable();
        return table!=null ? table.getName(): null;
    }
    
    /**
     * JPA hints trigger on annotation types. Returns true if the matched tree is the type
     * of an annotation, written as a simple name ({@code @Entity}) or fully qualified
     * ({@code @javax.persistence.Entity}). Other uses of the type, such as imports or
     * class literals, return false.
     *
     * @param path path of the tree matched by the trigger pattern
     * @return true if the tree is the annotation type of an annotation
     */
    public static boolean isAnnotationTrigger(TreePath path) {
        Tree.Kind kind = path.getLeaf().getKind();
        TreePath parent = path.getParentPath();
        return (kind == Tree.Kind.IDENTIFIER || kind == Tree.Kind.MEMBER_SELECT)
                && parent != null
                && parent.getLeaf().getKind() == Tree.Kind.ANNOTATION;
    }

    public static AnnotationMirror getFirstAnnotationFromGivenSet(Element element,
            Collection<String> searchedAnnotations){
        
        for (AnnotationMirror ann : element.getAnnotationMirrors()){
            String annType = ann.getAnnotationType().toString();
            
            if (searchedAnnotations.contains(annType)){
                return ann;
            }
        }
        
        return null;
    }
    
    /**
     *
     */
    public static AccessType findAccessType(TypeElement entityClass, Object modelElement){
        AccessType accessType = AccessType.INDETERMINED;
        
        if (modelElement instanceof Entity entity){
            String accessDef = entity.getAccess();
            
            if (Entity.FIELD_ACCESS.equals(accessDef)){
                accessType = AccessType.FIELD;
            }
            else if (Entity.PROPERTY_ACCESS.equals(accessDef)){
                accessType = AccessType.PROPERTY;
            }
        } else if (modelElement instanceof MappedSuperclass mappedSuperclass) {
            String accessDef = mappedSuperclass.getAccess();
            
            if (MappedSuperclass.FIELD_ACCESS.equals(accessDef)){
                accessType = AccessType.FIELD;
            }
            else if (MappedSuperclass.PROPERTY_ACCESS.equals(accessDef)){
                accessType = AccessType.PROPERTY;
            }            
        }
        
        if(!accessType.isDetermined()) {
        
            // look for the first element annotated with a JPA field annotation
            for (Element element : entityClass.getEnclosedElements()){
                if (element.getKind() == ElementKind.FIELD || element.getKind() == ElementKind.METHOD){
                    AnnotationMirror ann = getFirstAnnotationFromGivenSet(element, JPAAnnotations.ALL_MEMBER_LEVEL);

                    if (ann != null){
                        accessType = element.getKind() == ElementKind.FIELD ? AccessType.FIELD : AccessType.PROPERTY;

                        break;
                    }
                }
            }
        }
        
        if (accessType.isDetermined()){
            // check if access type is consistent
            Collection<? extends Element> otherElems = accessType == AccessType.FIELD
                    ? ElementFilter.methodsIn(entityClass.getEnclosedElements())
                    : ElementFilter.fieldsIn(entityClass.getEnclosedElements());
            AccessType  alllowedOppositeAccessType = accessType;
            
            for (Element element : otherElems){
                AnnotationMirror ann = getFirstAnnotationFromGivenSet(element, JPAAnnotations.ALL_MEMBER_LEVEL);
                
                if (ann != null){
                    String annType = ann.getAnnotationType().toString();
                    boolean valid = false;
                    AnnotationMirror annAccessType = getFirstAnnotationFromGivenSet(element, 
                            annType.startsWith(JPAAnnotations.JAKARTA_PERSISTENCE_PACKAGE_PREFIX) ? JAKARTA_ACCESS_TYPE_SINGLETON : JAVAX_ACCESS_TYPE_SINGLETON);
                    if(annAccessType != null) {
                        String annAccessTypeType = annAccessType.getAnnotationType().toString();
                        String alllowedOpposite;
                        if (annAccessTypeType.startsWith(JPAAnnotations.JAKARTA_PERSISTENCE_PACKAGE_PREFIX)) {
                            alllowedOpposite = alllowedOppositeAccessType == AccessType.FIELD
                                ? JPAAnnotations.JAKARTA_ACCESS_TYPE_PROPERTY
                                : JPAAnnotations.JAKARTA_ACCESS_TYPE_FIELD;
                        } else {
                            alllowedOpposite = alllowedOppositeAccessType == AccessType.FIELD
                                ? JPAAnnotations.JAVAX_ACCESS_TYPE_PROPERTY
                                : JPAAnnotations.JAVAX_ACCESS_TYPE_FIELD;
                        }
                        Map<? extends ExecutableElement, ? extends AnnotationValue> elementValues = ann.getElementValues();
                        if(elementValues != null) {
                            for(ExecutableElement el : elementValues.keySet()) {
                                if(el.getSimpleName().toString().equals("value")) {//NO18N
                                    if (alllowedOpposite.equals(elementValues.get(el).toString())) {
                                        valid = true;
                                        accessType = AccessType.MIXED;
                                        break;
                                    }
                                }
                            }
                        } 
                    }
                    if(!valid) {
                        accessType = AccessType.INCONSISTENT;
                        break;
                    }
                }
            }
        }
        
        return accessType;
    }
    
    /**
     * Utility method to find if a TypeElement uses jakarta persistence annotations. If there isn't any
     * annotation tries to resolve jakarta.persistence.Entity in classpath
     * @param clazz
     * @param elements
     * @return true if there is a annotation with jakarta prefix or jakarta.persistence.Entity in classpath 
     */
    public static boolean isJakarta(TypeElement clazz,Elements elements) {
        for (AnnotationMirror am : clazz.getAnnotationMirrors()) {
            String fqn = ((TypeElement) am.getAnnotationType().asElement())
                    .getQualifiedName().toString();
            if (fqn.startsWith(JPAAnnotations.JAKARTA_PERSISTENCE_PACKAGE_PREFIX)) {
                return true;
            }
            if (fqn.startsWith(JPAAnnotations.JAVAX_PERSISTENCE_PACKAGE_PREFIX)) {
                return false;
            }
        }
        // fallback: no JPA annotation on the class, so ask the compile classpath
        return elements.getTypeElement("jakarta.persistence.Entity") != null;
    }    

    /**
     * Finds the highest Java/Jakarta Persistence version available on the compile
     * classpath of the current compilation, using marker classes first added in each
     * version (same markers as PersistenceUtils.getJPAVersion(Project)).
     * <p>
     * Keep the marker classes in sync with
     * {@code org.netbeans.modules.j2ee.persistence.dd.PersistenceUtils#getJPAVersion(Project)}
     * and {@code PersistenceUtils#getJPAVersion(Library)}. This method works on the
     * compilation's own classpath, so it is not replaced by those methods.
     * @param elements elements of the current compilation
     * @return one of Persistence.VERSION_* constants or null if no persistence API is on classpath
     */
    public static String getJPAVersion(Elements elements) {
        if (elements.getTypeElement("jakarta.persistence.criteria.CriteriaSelect") != null) { //NOI18N
            return Persistence.VERSION_3_2;
        } else if (elements.getTypeElement("jakarta.persistence.spi.TransformerException") != null) { //NOI18N
            return Persistence.VERSION_3_1;
        } else if (elements.getTypeElement("jakarta.persistence.Entity") != null) { //NOI18N
            return Persistence.VERSION_3_0;
        } else if (elements.getTypeElement("javax.persistence.TableGenerators") != null) { //NOI18N
            return Persistence.VERSION_2_2;
        } else if (elements.getTypeElement("javax.persistence.criteria.CriteriaUpdate") != null) { //NOI18N
            return Persistence.VERSION_2_1;
        } else if (elements.getTypeElement("javax.persistence.criteria.JoinType") != null) { //NOI18N
            return Persistence.VERSION_2_0;
        } else if (elements.getTypeElement("javax.persistence.Entity") != null) { //NOI18N
            return Persistence.VERSION_1_0;
        }
        return null;
    }

    /**
     * Reads the version declared in persistence.xml of the persistence scope the file belongs to.
     * Parsed descriptors are cached by PersistenceMetadata.
     * @param file a source file
     * @return declared version or null if there is no persistence.xml (e.g. a Maven project without it)
     */
    public static String getPersistenceXmlVersion(FileObject file) {
        PersistenceScope scope = PersistenceScope.getPersistenceScope(file);
        FileObject xml = scope != null ? scope.getPersistenceXml() : null;
        if (xml == null) {
            return null;
        }
        try {
            Persistence persistence = PersistenceMetadata.getDefault().getRoot(xml);
            return persistence != null ? persistence.getVersion() : null;
        } catch (IOException | RuntimeException ex) {
            // RuntimeException: schema2beans throws on malformed persistence.xml, hints must not fail on it
            Logger.getLogger(JPAHelper.class.getName()).log(Level.FINE, null, ex);
            return null;
        }
    }

    /**
     * Effective persistence version for verification: the lower of the version declared
     * in persistence.xml and the version available on the compile classpath. If one of
     * them is unknown, the other one is used.
     * @param classpathVersion result of getJPAVersion(Elements), may be null
     * @param persistenceXmlVersion result of getPersistenceXmlVersion(FileObject), may be null
     * @return effective version or null if both are unknown
     */
    public static String getEffectiveJPAVersion(String classpathVersion, String persistenceXmlVersion) {
        if (persistenceXmlVersion == null) {
            return classpathVersion;
        }
        if (classpathVersion == null) {
            return persistenceXmlVersion;
        }
        return isAtLeast(persistenceXmlVersion, classpathVersion) ? classpathVersion : persistenceXmlVersion;
    }

    /**
     * @param version version to test, e.g. "3.1"; null means unknown
     * @param required minimal version, e.g. Persistence.VERSION_3_2
     * @return true if version is known and greater or equal to required
     */
    public static boolean isAtLeast(String version, String required) {
        if (version == null) {
            return false;
        }
        try {
            String[] v = version.trim().split("\\.");
            String[] r = required.split("\\.");
            for (int i = 0; i < Math.max(v.length, r.length); i++) {
                int vi = i < v.length ? Integer.parseInt(v[i]) : 0;
                int ri = i < r.length ? Integer.parseInt(r[i]) : 0;
                if (vi != ri) {
                    return vi > ri;
                }
            }
            return true;
        } catch (NumberFormatException ex) {
            return false;
        }
    }
}
