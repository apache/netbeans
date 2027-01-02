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

import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Constants for annotation classes defined by the Java Persistestence API
 *
 * @author Tomasz Slota
 */
public class JPAAnnotations {

    public static final String JAVAX_PERSISTENCE_PACKAGE_PREFIX = "javax.persistence."; //NOI18N
    public static final String JAKARTA_PERSISTENCE_PACKAGE_PREFIX = "jakarta.persistence."; //NOI18N

    //class level annotations...
    public static final String JAVAX_ENTITY = "javax.persistence.Entity"; //NOI18N
    public static final String JAVAX_MAPPED_SUPERCLASS = "javax.persistence.MappedSuperclass"; //NOI18N
    public static final String JAVAX_EMBEDDABLE = "javax.persistence.Embeddable"; // NOI18N
    public static final String JAVAX_ID_CLASS = "javax.persistence.IdClass"; //NOI18N
    public static final String JAVAX_SEQUENCE_GENERATOR = "javax.persistence.SequenceGenerator"; // NOI18N
    public static final String JAVAX_TABLE_GENERATOR = "javax.persistence.TableGenerator"; // NOI18N
    public static final String JAVAX_INHERITANCE = "javax.persistence.Inheritance"; // NOI18N
    public static final String JAVAX_DISCRIMINATOR_COLUMN = "javax.persistence.DiscriminatorColumn"; // NOI18N
    public static final String JAVAX_DISCRIMINATOR_VALUE = "javax.persistence.DiscriminatorValue"; // NOI18N
    public static final String JAVAX_TABLE = "javax.persistence.Table"; // NOI18N
    public static final String JAVAX_SECONDARY_TABLE = "javax.persistence.SecondaryTable"; // NOI18N
    public static final String JAVAX_SECONDARY_TABLES = "javax.persistence.SecondaryTables"; // NOI18N
    public static final String JAVAX_PK_JOIN_COLUMN = "javax.persistence.PrimaryKeyJoinColumn"; // NOI18N
    public static final String JAVAX_PK_JOIN_COLUMNS = "javax.persistence.PrimaryKeyJoinColumns"; // NOI18N
    public static final String JAVAX_ATTRIBUTE_OVERRIDE = "javax.persistence.AttributeOverride"; // NOI18N
    public static final String JAVAX_ATTRIBUTE_OVERRIDES = "javax.persistence.AttributeOverrides"; // NOI18N
    public static final String JAVAX_ASSOCIATION_OVERRIDE = "javax.persistence.AssociationOverride"; // NOI18N
    public static final String JAVAX_ASSOCIATION_OVERRIDES = "javax.persistence.AssociationOverrides"; // NOI18N
    public static final String JAVAX_NAMED_QUERY = "javax.persistence.NamedQuery"; // NOI18N
    public static final String JAVAX_NAMED_NATIVE_QUERY = "javax.persistence.NamedNativeQuery"; // NOI18N
    public static final String JAVAX_NAMED_QUERIES = "javax.persistence.NamedQueries"; // NOI18N
    public static final String JAVAX_NAMED_NATIVE_QUERIES = "javax.persistence.NamedNativeQueries"; // NOI18N
    public static final String JAVAX_ACCESS_TYPE = "javax.persistence.Access";//NOI18N
    public static final String JAVAX_ACCESS_TYPE_FIELD = "javax.persistence.AccessType.FIELD";//NOI18N
    public static final String JAVAX_ACCESS_TYPE_PROPERTY = "javax.persistence.AccessType.PROPERTY";//NOI18N
    
    public static final String JAKARTA_ENTITY = "jakarta.persistence.Entity"; //NOI18N
    public static final String JAKARTA_MAPPED_SUPERCLASS = "jakarta.persistence.MappedSuperclass"; //NOI18N
    public static final String JAKARTA_EMBEDDABLE = "jakarta.persistence.Embeddable"; //NOI18N
    public static final String JAKARTA_ID_CLASS = "jakarta.persistence.IdClass"; //NOI18N
    public static final String JAKARTA_SEQUENCE_GENERATOR = "jakarta.persistence.SequenceGenerator"; //NOI18N
    public static final String JAKARTA_TABLE_GENERATOR = "jakarta.persistence.TableGenerator"; //NOI18N
    public static final String JAKARTA_INHERITANCE = "jakarta.persistence.Inheritance"; //NOI18N
    public static final String JAKARTA_DISCRIMINATOR_COLUMN = "jakarta.persistence.DiscriminatorColumn"; //NOI18N
    public static final String JAKARTA_DISCRIMINATOR_VALUE = "jakarta.persistence.DiscriminatorValue"; //NOI18N
    public static final String JAKARTA_TABLE = "jakarta.persistence.Table"; //NOI18N
    public static final String JAKARTA_SECONDARY_TABLE = "jakarta.persistence.SecondaryTable"; //NOI18N
    public static final String JAKARTA_SECONDARY_TABLES = "jakarta.persistence.SecondaryTables"; //NOI18N
    public static final String JAKARTA_PK_JOIN_COLUMN = "jakarta.persistence.PrimaryKeyJoinColumn"; //NOI18N
    public static final String JAKARTA_PK_JOIN_COLUMNS = "jakarta.persistence.PrimaryKeyJoinColumns"; //NOI18N
    public static final String JAKARTA_ATTRIBUTE_OVERRIDE = "jakarta.persistence.AttributeOverride"; //NOI18N
    public static final String JAKARTA_ATTRIBUTE_OVERRIDES = "jakarta.persistence.AttributeOverrides"; //NOI18N
    public static final String JAKARTA_ASSOCIATION_OVERRIDE = "jakarta.persistence.AssociationOverride"; //NOI18N
    public static final String JAKARTA_ASSOCIATION_OVERRIDES = "jakarta.persistence.AssociationOverrides"; //NOI18N
    public static final String JAKARTA_NAMED_QUERY = "jakarta.persistence.NamedQuery"; //NOI18N
    public static final String JAKARTA_NAMED_NATIVE_QUERY = "jakarta.persistence.NamedNativeQuery"; //NOI18N
    public static final String JAKARTA_NAMED_QUERIES = "jakarta.persistence.NamedQueries"; //NOI18N
    public static final String JAKARTA_NAMED_NATIVE_QUERIES = "jakarta.persistence.NamedNativeQueries"; //NOI18N
    public static final String JAKARTA_ACCESS_TYPE = "jakarta.persistence.Access"; //NOI18N
    public static final String JAKARTA_ACCESS_TYPE_FIELD = "jakarta.persistence.AccessType.FIELD"; //NOI18N
    public static final String JAKARTA_ACCESS_TYPE_PROPERTY = "jakarta.persistence.AccessType.PROPERTY"; //NOI18N
    

    // member level annotations...
    public static final String JAVAX_ID = "javax.persistence.Id"; //NOI18N
    public static final String JAVAX_EMBEDDED_ID = "javax.persistence.EmbeddedId"; //NOI18N
    public static final String JAVAX_EMBEDDED = "javax.persistence.Embedded"; // NOI18N
    public static final String JAVAX_TRANSIENT = "javax.persistence.Transient"; //NOI18N
    public static final String JAVAX_VERSION = "javax.persistence.Version"; //NOI18N
    public static final String JAVAX_BASIC = "javax.persistence.Basic"; //NOI18N
    public static final String JAVAX_ENUMERATED = "javax.persistence.Enumerated"; //NOI18N
    public static final String JAVAX_GENERATED_VALUE = "javax.persistence.GeneratedValue"; // NOI18N
    public static final String JAVAX_ONE_TO_ONE = "javax.persistence.OneToOne"; // NOI18N
    public static final String JAVAX_ONE_TO_MANY = "javax.persistence.OneToMany"; // NOI18N
    public static final String JAVAX_MANY_TO_ONE = "javax.persistence.ManyToOne"; // NOI18N
    public static final String JAVAX_MANY_TO_MANY = "javax.persistence.ManyToMany"; // NOI18N
    public static final String JAVAX_MAP_KEY = "javax.persistence.MapKey"; //NOI18N
    public static final String JAVAX_LOB = "javax.persistence.Lob"; //NOI18N
    public static final String JAVAX_TEMPORAL = "javax.persistence.Temporal"; //NOI18N
    public static final String JAVAX_TEMPORAL_TYPE_DATE = "javax.persistence.TemporalType.DATE"; //NOI18N
    public static final String JAVAX_COLUMN = "javax.persistence.Column"; // NOI18N
    public static final String JAVAX_JOIN_COLUMN = "javax.persistence.JoinColumn"; // NOI18N
    public static final String JAVAX_JOIN_COLUMNS = "javax.persistence.JoinColumns"; // NOI18N
    public static final String JAVAX_JOIN_TABLE = "javax.persistence.JoinTable"; //NOI18N
    public static final String JAVAX_ELEMENT_COLLECTION = "javax.persistence.ElementCollection"; //NOI18N

    public static final String JAKARTA_ID = "jakarta.persistence.Id"; //NOI18N
    public static final String JAKARTA_EMBEDDED_ID = "jakarta.persistence.EmbeddedId"; //NOI18N
    public static final String JAKARTA_EMBEDDED = "jakarta.persistence.Embedded"; //NOI18N
    public static final String JAKARTA_TRANSIENT = "jakarta.persistence.Transient"; //NOI18N
    public static final String JAKARTA_VERSION = "jakarta.persistence.Version"; //NOI18N
    public static final String JAKARTA_BASIC = "jakarta.persistence.Basic"; //NOI18N
    public static final String JAKARTA_ENUMERATED = "jakarta.persistence.Enumerated"; //NOI18N
    public static final String JAKARTA_GENERATED_VALUE = "jakarta.persistence.GeneratedValue"; //NOI18N
    public static final String JAKARTA_ONE_TO_ONE = "jakarta.persistence.OneToOne"; //NOI18N
    public static final String JAKARTA_ONE_TO_MANY = "jakarta.persistence.OneToMany"; //NOI18N
    public static final String JAKARTA_MANY_TO_ONE = "jakarta.persistence.ManyToOne"; //NOI18N
    public static final String JAKARTA_MANY_TO_MANY = "jakarta.persistence.ManyToMany"; //NOI18N
    public static final String JAKARTA_MAP_KEY = "jakarta.persistence.MapKey"; //NOI18N
    public static final String JAKARTA_LOB = "jakarta.persistence.Lob"; //NOI18N
    public static final String JAKARTA_TEMPORAL = "jakarta.persistence.Temporal"; //NOI18N
    public static final String JAKARTA_TEMPORAL_TYPE_DATE = "jakarta.persistence.TemporalType.DATE"; //NOI18N
    public static final String JAKARTA_COLUMN = "jakarta.persistence.Column"; //NOI18N
    public static final String JAKARTA_JOIN_COLUMN = "jakarta.persistence.JoinColumn"; //NOI18N
    public static final String JAKARTA_JOIN_COLUMNS = "jakarta.persistence.JoinColumns"; //NOI18N
    public static final String JAKARTA_JOIN_TABLE = "jakarta.persistence.JoinTable"; //NOI18N
    public static final String JAKARTA_ELEMENT_COLLECTION = "jakarta.persistence.ElementCollection"; //NOI18N
    
    // other types...
    public static final String JAVAX_ENTITY_MANAGER = "javax.persistence.EntityManager"; //NOI18N
    public static final String JAKARTA_ENTITY_MANAGER = "jakarta.persistence.EntityManager"; //NOI18N

    public static final Set<String> JAVAX_MEMBER_LEVEL = Set.of(
            JAVAX_ID, JAVAX_EMBEDDED_ID, JAVAX_EMBEDDED, JAVAX_TRANSIENT, JAVAX_VERSION, JAVAX_BASIC, 
            JAVAX_ENUMERATED, JAVAX_GENERATED_VALUE, JAVAX_ONE_TO_ONE, JAVAX_ONE_TO_MANY, JAVAX_MANY_TO_ONE, 
            JAVAX_MANY_TO_MANY, JAVAX_MAP_KEY, JAVAX_LOB, JAVAX_TEMPORAL, JAVAX_COLUMN, JAVAX_JOIN_COLUMN, 
            JAVAX_JOIN_COLUMNS, JAVAX_JOIN_TABLE, JAVAX_ELEMENT_COLLECTION);    

    public static final Set<String> JAKARTA_MEMBER_LEVEL = Set.of(
            JAKARTA_ID, JAKARTA_EMBEDDED_ID, JAKARTA_EMBEDDED, JAKARTA_TRANSIENT, JAKARTA_VERSION, JAKARTA_BASIC, 
            JAKARTA_ENUMERATED, JAKARTA_GENERATED_VALUE, JAKARTA_ONE_TO_ONE, JAKARTA_ONE_TO_MANY, JAKARTA_MANY_TO_ONE, 
            JAKARTA_MANY_TO_MANY, JAKARTA_MAP_KEY, JAKARTA_LOB, JAKARTA_TEMPORAL, JAKARTA_COLUMN, JAKARTA_JOIN_COLUMN, 
            JAKARTA_JOIN_COLUMNS, JAKARTA_JOIN_TABLE, JAKARTA_ELEMENT_COLLECTION);    

    public static final Set<String> ALL_MEMBER_LEVEL = Stream.concat(JAVAX_MEMBER_LEVEL.stream(), JAKARTA_MEMBER_LEVEL.stream())
            .collect(Collectors.toUnmodifiableSet());
    
    // annotation methods...
    //nullable attribute in annotations like Column, JoinColumn etc.
    public static final String NULLABLE_ATTR = "nullable"; // NOI18N

    //value attribute in annotations with single attribute
    public static final String VALUE_ATTR = "value"; //NOI18N

    public static final String NAME_ATTR = "name"; //NOI18N

}
